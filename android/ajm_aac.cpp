// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

#include "core/libraries/ajm/ajm_aac.h"
#include "core/libraries/ajm/ajm_result.h"

#include <algorithm>
#include <array>
#include <cstring>
#include <limits>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
}

namespace Libraries::Ajm {

struct AjmAacDecoder::Decoder {
  AVCodecContext *context =
      avcodec_alloc_context3(avcodec_find_decoder(AV_CODEC_ID_AAC));
  AVPacket *packet = av_packet_alloc();
  AVFrame *decoded = av_frame_alloc();
  AVFrame *converted = av_frame_alloc();
  SwrContext *resampler = nullptr;
  u32 frame_samples = 0;
  u32 bitrate = 0;
  int open_error = AVERROR(ENOMEM);

  ~Decoder() {
    swr_free(&resampler);
    av_frame_free(&converted);
    av_frame_free(&decoded);
    av_packet_free(&packet);
    avcodec_free_context(&context);
  }
};

static constexpr size_t AdtsHeaderSize = 7;
static constexpr auto RawBytesOption = "ajm_raw_bytes";

static DecoderResult DecodeError(int error) {
  LOG_ERROR(Lib_Ajm, "FFmpeg AAC decoding failed: {}", error);
  return {
      .result = ORBIS_AJM_RESULT_CODEC_ERROR | ORBIS_AJM_RESULT_FATAL,
      .internal_result = error,
  };
}

AjmAacDecoder::AjmAacDecoder(AjmFormatEncoding format, AjmAacCodecFlags flags,
                             u32 channels)
    : m_format(format), m_flags(flags), m_channels(channels) {}

AjmAacDecoder::~AjmAacDecoder() = default;

void AjmAacDecoder::Reset() {
  m_decoder = std::make_unique<Decoder>();
  auto &decoder = *m_decoder;
  m_skip_frames =
      True(m_flags & AjmAacCodecFlags::EnableNondelayOutput) ? 0 : 2;
  if (!decoder.context || !decoder.context->codec || !decoder.packet ||
      !decoder.decoded || !decoder.converted) {
    return;
  }

  if (m_init_params.config_type == ConfigType::RAW) {
    static constexpr std::array channel_configs{2, 1, 2, 3, 4, 5, 6, 11, 12};
    if (m_init_params.sampling_freq_type >= 12 ||
        m_channels >= channel_configs.size()) {
      decoder.open_error = AVERROR_INVALIDDATA;
      return;
    }
    auto *context = decoder.context;
    context->extradata =
        static_cast<u8 *>(av_mallocz(2 + AV_INPUT_BUFFER_PADDING_SIZE));
    if (!context->extradata) {
      return;
    }
    // ISO AudioSpecificConfig: AAC-LC, indexed sample rate, channel
    // configuration.
    const u32 frequency = m_init_params.sampling_freq_type;
    context->extradata_size = 2;
    context->extradata[0] = (2 << 3) | (frequency >> 1);
    context->extradata[1] =
        ((frequency & 1) << 7) | (channel_configs[m_channels] << 3);
    // The packaged FFmpeg reports the access unit length for concatenated RAW
    // input.
    av_opt_set_int(context->priv_data, RawBytesOption, 1, 0);
  } else if (m_init_params.config_type != ConfigType::ADTS) {
    decoder.open_error = AVERROR_INVALIDDATA;
    return;
  }
  decoder.open_error =
      avcodec_open2(decoder.context, decoder.context->codec, nullptr);
}

void AjmAacDecoder::Initialize(const void *buffer, u32 buffer_size) {
  ASSERT(buffer_size == sizeof(m_init_params));
  std::memcpy(&m_init_params, buffer, sizeof(m_init_params));
  Reset();
}

void AjmAacDecoder::GetInfo(void *out_info) const {
  const auto profile =
      m_decoder && m_decoder->context ? m_decoder->context->profile : 0;
  *static_cast<AjmSidebandDecM4aacCodecInfo *>(out_info) = {
      .heaac = profile == AV_PROFILE_AAC_HE || profile == AV_PROFILE_AAC_HE_V2,
  };
}

AjmSidebandFormat AjmAacDecoder::GetFormat() const {
  const auto *context = m_decoder ? m_decoder->context : nullptr;
  const u32 channels = context ? context->ch_layout.nb_channels : 0;
  const bool known_mask = channels == 1 || channels == 2 || channels == 4 ||
                          channels == 6 || channels == 8;
  return {
      .num_channels = channels,
      .channel_mask = known_mask ? GetChannelMask(channels) : 0,
      .sampl_freq = context ? static_cast<u32>(context->sample_rate) : 0,
      .sample_encoding = m_format,
      .bitrate = m_decoder ? m_decoder->bitrate : 0,
  };
}

u32 AjmAacDecoder::GetMinimumInputSize() const {
  return m_init_params.config_type == ConfigType::ADTS ? AdtsHeaderSize : 1;
}

u32 AjmAacDecoder::GetNextFrameSize(const AjmInstanceGapless &gapless) const {
  if (!m_decoder || !m_decoder->frame_samples || m_skip_frames != 0) {
    return 0;
  }
  const auto samples =
      m_decoder->frame_samples -
      std::min<u32>(gapless.current.skip_samples, m_decoder->frame_samples);
  const auto limit =
      gapless.init.total_samples ? gapless.current.total_samples : samples;
  return std::min(samples, limit) * GetFormat().num_channels *
         GetPCMSize(m_format);
}

DecoderResult AjmAacDecoder::ProcessData(std::span<u8> &input,
                                         SparseOutputBuffer &output,
                                         AjmInstanceGapless &gapless) {
  if (!m_decoder || m_decoder->open_error < 0) {
    return DecodeError(m_decoder ? m_decoder->open_error : AVERROR(EINVAL));
  }

  size_t frame_size = input.size();
  if (input.size() < GetMinimumInputSize()) {
    return {.result = ORBIS_AJM_RESULT_PARTIAL_INPUT};
  }
  if (m_init_params.config_type == ConfigType::ADTS) {
    if (input[0] != 0xff || (input[1] & 0xf6) != 0xf0) {
      return DecodeError(AVERROR_INVALIDDATA);
    }
    frame_size = ((input[3] & 3) << 11) | (input[4] << 3) | (input[5] >> 5);
    if (frame_size < AdtsHeaderSize + ((input[1] & 1) ? 0 : 2)) {
      return DecodeError(AVERROR_INVALIDDATA);
    }
    if (frame_size > input.size()) {
      return {.result = ORBIS_AJM_RESULT_PARTIAL_INPUT};
    }
  }
  if (frame_size > std::numeric_limits<int>::max() / 8) {
    return DecodeError(AVERROR_INVALIDDATA);
  }

  auto &decoder = *m_decoder;
  int error = av_new_packet(decoder.packet, static_cast<int>(frame_size));
  if (error < 0) {
    return DecodeError(error);
  }
  std::memcpy(decoder.packet->data, input.data(), frame_size);
  error = avcodec_send_packet(decoder.context, decoder.packet);
  av_packet_unref(decoder.packet);
  if (error < 0) {
    return DecodeError(error);
  }

  error = avcodec_receive_frame(decoder.context, decoder.decoded);
  if (error < 0) {
    return DecodeError(error);
  }
  const auto &decoded = *decoder.decoded;
  if (m_init_params.config_type == ConfigType::RAW) {
    int64_t raw_bytes = 0;
    if (av_opt_get_int(decoder.context->priv_data, RawBytesOption, 0,
                       &raw_bytes) == 0) {
      if (raw_bytes <= 0 || static_cast<u64>(raw_bytes) > frame_size) {
        return DecodeError(AVERROR_INVALIDDATA);
      }
      frame_size = raw_bytes;
    }
  }
  const auto channels = static_cast<u32>(decoded.ch_layout.nb_channels);
  if (channels == 0 || decoded.nb_samples <= 0 || decoded.sample_rate <= 0) {
    return DecodeError(AVERROR_INVALIDDATA);
  }
  decoder.frame_samples = decoded.nb_samples;
  decoder.bitrate =
      u64(frame_size) * 8 * decoded.sample_rate / decoder.frame_samples;
  input = input.subspan(frame_size);
  DecoderResult result{.frames_decoded = 1};
  if (m_skip_frames > 0) {
    --m_skip_frames;
    return result;
  }

  auto &converted = *decoder.converted;
  av_frame_unref(&converted);
  constexpr std::array formats{AV_SAMPLE_FMT_S16, AV_SAMPLE_FMT_S32,
                               AV_SAMPLE_FMT_FLT};
  converted.format = formats.at(static_cast<size_t>(m_format));
  converted.sample_rate = decoded.sample_rate;
  error = av_channel_layout_copy(&converted.ch_layout, &decoded.ch_layout);
  if (error < 0) {
    return DecodeError(error);
  }
  if (!decoder.resampler) {
    decoder.resampler = swr_alloc();
    if (!decoder.resampler) {
      return DecodeError(AVERROR(ENOMEM));
    }
  }
  error = swr_convert_frame(decoder.resampler, &converted, &decoded);
  if (error == AVERROR_INPUT_CHANGED || error == AVERROR_OUTPUT_CHANGED ||
      error == (AVERROR_INPUT_CHANGED | AVERROR_OUTPUT_CHANGED)) {
    error = swr_config_frame(decoder.resampler, &converted, &decoded);
    if (error >= 0) {
      error = swr_convert_frame(decoder.resampler, &converted, &decoded);
    }
  }
  if (error < 0) {
    return DecodeError(error);
  }

  const auto skip =
      std::min<u32>(gapless.current.skip_samples, converted.nb_samples);
  const auto available = converted.nb_samples - skip;
  const auto samples = gapless.init.total_samples
                           ? std::min(available, gapless.current.total_samples)
                           : available;
  if (samples != 0) {
    const auto frame_bytes = channels * GetPCMSize(m_format);
    const auto pcm = std::span(converted.data[0] + skip * frame_bytes,
                               samples * frame_bytes);
    result.samples_written = output.Write(pcm) / frame_bytes;
  }
  gapless.current.skip_samples -= skip;
  gapless.current.skipped_samples +=
      decoder.frame_samples - result.samples_written;
  if (gapless.init.total_samples != 0) {
    gapless.current.total_samples -= result.samples_written;
  }
  return result;
}

} // namespace Libraries::Ajm
