// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

/** Only the navigation labels, also used for their accessible names and page headings. */
enum CompanionTabText {
    ENGLISH("Map", "Missions", "Gear", "Camera"),
    SPANISH("Mapa", "Misiones", "Equipo", "Cámara"),
    FRENCH("Carte", "Missions", "Équipement", "Appareil photo"),
    BRAZILIAN_PORTUGUESE("Mapa", "Missões", "Equipamento", "Câmera"),
    GERMAN("Karte", "Missionen", "Ausrüstung", "Kamera"),
    ITALIAN("Mappa", "Missioni", "Equipaggiamento", "Fotocamera"),
    JAPANESE("マップ", "ミッション", "装備", "カメラ");

    static final int COUNT = 4;
    private final String[] labels;

    CompanionTabText(String map, String missions, String gear, String camera) {
        labels = new String[] {map, missions, gear, camera};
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
