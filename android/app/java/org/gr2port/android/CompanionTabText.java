// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

/** Companion navigation and primary Camera controls in the running game's language. */
enum CompanionTabText {
    ENGLISH("Map", "Missions", "Gear", "Camera",
            "Open camera", "Put away camera", "Hide viewfinder", "Show viewfinder",
            "Save screenshot", "Expand live view", "Back to live view"),
    SPANISH("Mapa", "Misiones", "Equipo", "Cámara",
            "Abrir cámara", "Guardar cámara", "Ocultar visor", "Mostrar visor",
            "Guardar captura", "Ampliar vista en directo", "Volver a la vista en directo"),
    FRENCH("Carte", "Missions", "Équipement", "Appareil photo",
            "Sortir l’appareil photo", "Ranger l’appareil photo", "Masquer le viseur", "Afficher le viseur",
            "Enregistrer la capture", "Agrandir la vue en direct", "Revenir à la vue en direct"),
    BRAZILIAN_PORTUGUESE("Mapa", "Missões", "Equipamento", "Câmera",
            "Abrir câmera", "Guardar câmera", "Ocultar visor", "Mostrar visor",
            "Salvar captura", "Ampliar visualização ao vivo", "Voltar à visualização ao vivo"),
    GERMAN("Karte", "Missionen", "Ausrüstung", "Kamera",
            "Kamera öffnen", "Kamera wegstecken", "Sucher ausblenden", "Sucher einblenden",
            "Screenshot speichern", "Livebild vergrößern", "Zurück zum Livebild"),
    ITALIAN("Mappa", "Missioni", "Equipaggiamento", "Fotocamera",
            "Apri fotocamera", "Riponi fotocamera", "Nascondi mirino", "Mostra mirino",
            "Salva schermata", "Ingrandisci vista live", "Torna alla vista live"),
    JAPANESE("マップ", "ミッション", "装備", "カメラ",
            "カメラを出す", "カメラをしまう", "ビューファインダーを隠す", "ビューファインダーを表示",
            "スクリーンショットを保存", "ライブビューを拡大", "ライブビューに戻る");

    enum Camera { OPEN, PUT_AWAY, HIDE_VIEWFINDER, SHOW_VIEWFINDER, SAVE_SCREENSHOT, EXPAND_LIVE, BACK_TO_LIVE }

    enum CameraFeed { GAME_VIEW, PAUSED, WAITING, UNAVAILABLE, TIMEOUT, INTERRUPTED }

    private static final String[][] CAMERA_FEED = {
            {"Game view", "Game view paused", "Waiting for game view",
                    "Game view unavailable", "Game view request timed out. Retrying…", "Game view interrupted. Waiting for a fresh frame."}, // ENGLISH
            {"Vista del juego", "Vista del juego en pausa", "Esperando la vista del juego",
                    "Vista del juego no disponible", "La vista del juego no respondió a tiempo. Reintentando.", "Vista del juego interrumpida. Esperando una nueva imagen."}, // SPANISH
            {"Vue du jeu", "Vue du jeu en pause", "En attente de la vue du jeu",
                    "Vue du jeu indisponible", "La vue du jeu ne répond pas. Nouvelle tentative.", "Vue du jeu interrompue. En attente d’une nouvelle image."}, // FRENCH
            {"Tela do jogo", "Tela do jogo pausada", "Aguardando a tela do jogo",
                    "Tela do jogo indisponível", "A tela do jogo não respondeu a tempo. Tentando novamente.", "Tela do jogo interrompida. Aguardando um novo quadro."}, // BRAZILIAN_PORTUGUESE
            {"Spielansicht", "Spielansicht pausiert", "Warten auf die Spielansicht",
                    "Spielansicht nicht verfügbar", "Zeitlimit für die Spielansicht erreicht. Neuer Versuch.", "Spielansicht unterbrochen. Warten auf ein neues Bild."}, // GERMAN
            {"Vista di gioco", "Vista di gioco in pausa", "In attesa della vista di gioco",
                    "Vista di gioco non disponibile", "La vista di gioco non ha risposto in tempo. Nuovo tentativo.", "Vista di gioco interrotta. In attesa di una nuova immagine."}, // ITALIAN
            {"ゲーム画面", "ゲーム画面は一時停止中", "ゲーム画面を待機中",
                    "ゲーム画面を利用できません", "ゲーム画面の取得がタイムアウトしました。再試行します。", "ゲーム画面が途切れました。新しい画面を待機中です。"}, // JAPANESE
    };

    String cameraFeed(CameraFeed state) {
        return CAMERA_FEED[ordinal()][state.ordinal()];
    }

    enum CameraPhoto { GAME_ALBUM, PORT_NOTE, REVIEW_LATEST, NO_PORT_CAPTURES }

    private static final String[][] CAMERA_PHOTO = {
            {"Picture roll", "Port PNGs are separate from the game's picture roll.", "Review latest photo", "No recorded port screenshots yet. Game Picture Roll is separate."},
            {"\u00c1lbum del juego", "Las capturas PNG del port no se guardan en el \u00e1lbum del juego.", "Ver la \u00faltima captura", "A\u00fan no hay capturas del port. El \u00e1lbum del juego es independiente."},
            {"Album du jeu", "Les captures PNG du port ne sont pas enregistr\u00e9es dans l\u2019album du jeu.", "Voir la derni\u00e8re capture", "Pas encore de captures du port. L\u2019album du jeu est s\u00e9par\u00e9."},
            {"\u00c1lbum do jogo", "As capturas PNG do port n\u00e3o s\u00e3o salvas no \u00e1lbum do jogo.", "Ver a \u00faltima captura", "Ainda n\u00e3o h\u00e1 capturas do port. O \u00e1lbum do jogo \u00e9 separado."},
            {"Fotoalbum im Spiel", "PNG-Aufnahmen des Ports werden nicht im Fotoalbum des Spiels gespeichert.", "Letzte Aufnahme ansehen", "Noch keine Aufnahmen des Ports. Das Fotoalbum im Spiel ist separat."},
            {"Album di gioco", "Le catture PNG del port non vengono salvate nell\u2019album di gioco.", "Vedi l\u2019ultima cattura", "Nessuna cattura del port. L\u2019album di gioco \u00e8 separato."},
            {"\u30b2\u30fc\u30e0\u5185\u30a2\u30eb\u30d0\u30e0", "\u79fb\u690d\u7248\u306ePNG\u753b\u50cf\u306f\u30b2\u30fc\u30e0\u5185\u30a2\u30eb\u30d0\u30e0\u306b\u306f\u4fdd\u5b58\u3055\u308c\u307e\u305b\u3093\u3002", "\u6700\u65b0\u306e\u30b9\u30af\u30ea\u30fc\u30f3\u30b7\u30e7\u30c3\u30c8\u3092\u8868\u793a", "\u79fb\u690d\u7248\u306e\u30b9\u30af\u30ea\u30fc\u30f3\u30b7\u30e7\u30c3\u30c8\u306f\u307e\u3060\u3042\u308a\u307e\u305b\u3093\u3002\u30b2\u30fc\u30e0\u5185\u30a2\u30eb\u30d0\u30e0\u3068\u306f\u5225\u3067\u3059\u3002"},
    };

    String cameraPhoto(CameraPhoto text) {
        return CAMERA_PHOTO[ordinal()][text.ordinal()];
    }

    private static final String[][] CAMERA_CADENCE = {
            {"Preview: 1 fps", "Preview: up to 4 fps", "Camera preview: 1 frame per second. Tap for smoother framing.", "Camera preview: up to 4 frames per second. Tap to use 1."},
            {"Vista previa: 1 fps", "Vista previa: hasta 4 fps", "Vista previa de la c\u00e1mara: 1 fotograma por segundo. Toca para ver una imagen m\u00e1s fluida.", "Vista previa de la c\u00e1mara: hasta 4 fotogramas por segundo. Toca para volver a 1."},
            {"Aper\u00e7u : 1 i/s", "Aper\u00e7u : jusqu\u2019\u00e0 4 i/s", "Aper\u00e7u de l\u2019appareil photo : 1 image par seconde. Touchez pour un aper\u00e7u plus fluide.", "Aper\u00e7u de l\u2019appareil photo : jusqu\u2019\u00e0 4 images par seconde. Touchez pour revenir \u00e0 1."},
            {"Pr\u00e9via: 1 fps", "Pr\u00e9via: at\u00e9 4 fps", "Pr\u00e9via da c\u00e2mera: 1 quadro por segundo. Toque para uma pr\u00e9via mais fluida.", "Pr\u00e9via da c\u00e2mera: at\u00e9 4 quadros por segundo. Toque para voltar a 1."},
            {"Vorschau: 1 Bild/s", "Vorschau: bis zu 4 Bilder/s", "Kameravorschau: 1 Bild pro Sekunde. F\u00fcr eine fl\u00fcssigere Vorschau antippen.", "Kameravorschau: bis zu 4 Bilder pro Sekunde. Antippen, um zu 1 zur\u00fcckzukehren."},
            {"Anteprima: 1 fps", "Anteprima: fino a 4 fps", "Anteprima della fotocamera: 1 fotogramma al secondo. Tocca per un\u2019anteprima pi\u00f9 fluida.", "Anteprima della fotocamera: fino a 4 fotogrammi al secondo. Tocca per tornare a 1."},
            {"\u30d7\u30ec\u30d3\u30e5\u30fc\uff1a\u6bce\u79d21\u30b3\u30de", "\u30d7\u30ec\u30d3\u30e5\u30fc\uff1a\u6700\u5927\u6bce\u79d24\u30b3\u30de", "\u30ab\u30e1\u30e9\u30d7\u30ec\u30d3\u30e5\u30fc\u306f\u6bce\u79d21\u30b3\u30de\u3067\u3059\u3002\u30bf\u30c3\u30d7\u3059\u308b\u3068\u6ed1\u3089\u304b\u306b\u306a\u308a\u307e\u3059\u3002", "\u30ab\u30e1\u30e9\u30d7\u30ec\u30d3\u30e5\u30fc\u306f\u6700\u5927\u6bce\u79d24\u30b3\u30de\u3067\u3059\u3002\u30bf\u30c3\u30d7\u3059\u308b\u3068\u6bce\u79d21\u30b3\u30de\u306b\u623b\u308a\u307e\u3059\u3002"},
    };

    String cameraCadence(boolean smoother, boolean accessible) {
        return CAMERA_CADENCE[ordinal()][(accessible ? 2 : 0) + (smoother ? 1 : 0)];
    }

    static final int COUNT = 4;
    private final String[] labels;

    private final String[] cameraLabels;

    CompanionTabText(String map, String missions, String gear, String camera,
                     String open, String putAway, String hide, String show, String save,
                     String expand, String back) {
        labels = new String[] {map, missions, gear, camera};
        cameraLabels = new String[] {open, putAway, hide, show, save, expand, back};
    }

    String camera(Camera action) {
        return cameraLabels[action.ordinal()];
    }

    String label(int index) {
        return labels[index];
    }

    static CompanionTabText forConsoleLanguage(int language) {
        // Stable PS4 console IDs from LauncherLanguage; this never affects the guest locale.
        switch (language) {
            case 0: return JAPANESE;
            case 2: case 22: return FRENCH;
            case 3: case 20: return SPANISH;
            case 4: return GERMAN;
            case 5: return ITALIAN;
            case 17: return BRAZILIAN_PORTUGUESE;
            default: return ENGLISH;
        }
    }
}
