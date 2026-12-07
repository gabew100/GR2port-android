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
