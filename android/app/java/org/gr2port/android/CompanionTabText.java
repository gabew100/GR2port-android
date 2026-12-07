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

    enum MapFeed {
        PAUSED, WAITING_DATA, SWITCHING, WAITING_NEW, TIMEOUT, UNAVAILABLE, REFRESHING,
        LAST_FRAME, INTERRUPTED, WAITING_FIRST, WAITING_GAME_MAP
    }

    private static final String[][] MAP_FEED = {
            {"Companion paused. Return to the game.", "Waiting for game data", "Switching map view\u2026",
                    "Waiting for the new map frame", "Map change timed out. Refreshing view\u2026", "Map change unavailable. Refreshing view\u2026",
                    "Refreshing map view\u2026", "Showing last map frame", "Map interrupted. Waiting for a fresh frame.",
                    "Waiting for first map frame", "Waiting for the game's map"},
            {"Compa\u00f1ero en pausa. Vuelve al juego.", "Esperando datos del juego", "Cambiando la vista del mapa\u2026",
                    "Esperando una imagen del nuevo mapa", "El cambio de mapa tard\u00f3 demasiado. Actualizando la vista\u2026", "No se pudo cambiar de mapa. Actualizando la vista\u2026",
                    "Actualizando la vista del mapa\u2026", "Mostrando la \u00faltima imagen del mapa", "Vista del mapa interrumpida. Esperando una nueva imagen.",
                    "Esperando la primera imagen del mapa", "Esperando el mapa del juego"},
            {"Compagnon en pause. Revenez au jeu.", "En attente des donn\u00e9es du jeu", "Changement de vue de la carte\u2026",
                    "En attente d\u2019une image de la nouvelle carte", "Le changement de carte n\u2019a pas abouti \u00e0 temps. Actualisation de la vue\u2026", "Impossible de changer de carte. Actualisation de la vue\u2026",
                    "Actualisation de la carte\u2026", "Derni\u00e8re image de la carte affich\u00e9e", "Affichage interrompu. En attente d\u2019une nouvelle image.",
                    "En attente de la premi\u00e8re image de la carte", "En attente de la carte du jeu"},
            {"Companheiro pausado. Volte ao jogo.", "Aguardando dados do jogo", "Alterando a visualiza\u00e7\u00e3o do mapa\u2026",
                    "Aguardando uma imagem do novo mapa", "A mudan\u00e7a de mapa demorou demais. Atualizando a visualiza\u00e7\u00e3o\u2026", "N\u00e3o foi poss\u00edvel mudar de mapa. Atualizando a visualiza\u00e7\u00e3o\u2026",
                    "Atualizando a visualiza\u00e7\u00e3o do mapa\u2026", "Mostrando a \u00faltima imagem do mapa", "Visualiza\u00e7\u00e3o interrompida. Aguardando uma nova imagem.",
                    "Aguardando a primeira imagem do mapa", "Aguardando o mapa do jogo"},
            {"Begleiter pausiert. Kehre zum Spiel zur\u00fcck.", "Warten auf Spieldaten", "Kartenansicht wird gewechselt\u2026",
                    "Warten auf ein Bild der neuen Karte", "Zeitlimit f\u00fcr Kartenwechsel erreicht. Ansicht wird aktualisiert\u2026", "Kartenwechsel nicht verf\u00fcgbar. Ansicht wird aktualisiert\u2026",
                    "Kartenansicht wird aktualisiert\u2026", "Letztes Kartenbild wird angezeigt", "Kartenansicht unterbrochen. Warten auf ein neues Bild.",
                    "Warten auf das erste Kartenbild", "Warten auf die Karte im Spiel"},
            {"Companion in pausa. Torna al gioco.", "In attesa dei dati di gioco", "Cambio della vista della mappa\u2026",
                    "In attesa di un\u2019immagine della nuova mappa", "Tempo scaduto per il cambio di mappa. Aggiornamento della vista\u2026", "Impossibile cambiare mappa. Aggiornamento della vista\u2026",
                    "Aggiornamento della vista della mappa\u2026", "Ultima immagine della mappa", "Visualizzazione interrotta. In attesa di una nuova immagine.",
                    "In attesa della prima immagine della mappa", "In attesa della mappa di gioco"},
            {"\u30b3\u30f3\u30d1\u30cb\u30aa\u30f3\u306f\u4e00\u6642\u505c\u6b62\u4e2d\u3067\u3059\u3002\u30b2\u30fc\u30e0\u306b\u623b\u3063\u3066\u304f\u3060\u3055\u3044\u3002", "\u30b2\u30fc\u30e0\u30c7\u30fc\u30bf\u3092\u5f85\u3063\u3066\u3044\u307e\u3059", "\u30de\u30c3\u30d7\u306e\u8868\u793a\u3092\u5207\u308a\u66ff\u3048\u3066\u3044\u307e\u3059\u2026",
                    "\u5207\u308a\u66ff\u3048\u5f8c\u306e\u30de\u30c3\u30d7\u753b\u50cf\u3092\u5f85\u3063\u3066\u3044\u307e\u3059", "\u30de\u30c3\u30d7\u306e\u5207\u308a\u66ff\u3048\u304c\u30bf\u30a4\u30e0\u30a2\u30a6\u30c8\u3057\u307e\u3057\u305f\u3002\u8868\u793a\u3092\u66f4\u65b0\u3057\u3066\u3044\u307e\u3059\u2026", "\u30de\u30c3\u30d7\u3092\u5207\u308a\u66ff\u3048\u3089\u308c\u307e\u305b\u3093\u3002\u8868\u793a\u3092\u66f4\u65b0\u3057\u3066\u3044\u307e\u3059\u2026",
                    "\u30de\u30c3\u30d7\u306e\u8868\u793a\u3092\u66f4\u65b0\u3057\u3066\u3044\u307e\u3059\u2026", "\u6700\u5f8c\u306b\u53d6\u5f97\u3057\u305f\u30de\u30c3\u30d7\u753b\u50cf\u3092\u8868\u793a\u3057\u3066\u3044\u307e\u3059", "\u30de\u30c3\u30d7\u306e\u8868\u793a\u304c\u4e2d\u65ad\u3055\u308c\u307e\u3057\u305f\u3002\u65b0\u3057\u3044\u753b\u50cf\u3092\u5f85\u3063\u3066\u3044\u307e\u3059\u3002",
                    "\u6700\u521d\u306e\u30de\u30c3\u30d7\u753b\u50cf\u3092\u5f85\u3063\u3066\u3044\u307e\u3059", "\u30b2\u30fc\u30e0\u5185\u306e\u30de\u30c3\u30d7\u3092\u5f85\u3063\u3066\u3044\u307e\u3059"},
    };

    String mapFeed(MapFeed state) {
        return MAP_FEED[ordinal()][state.ordinal()];
    }

    enum MapNav {
        WORLD, DISTRICT, WORLD_MAP, RETURN_DISTRICT, QUICK_MENU, CLOSE_MENU, CLOSE_MAP_MENU,
        ZOOM_IN, ZOOM_OUT, CENTER, SELECT_DISTRICT
    }

    private static final String[][] MAP_NAV = {
            {"World", "District", "World map", "Return to district map",
                    "Quick menu", "Close menu", "Close map menu",
                    "Zoom in", "Zoom out", "Center on Kat", "Select district"},
            {"Mundo", "Distrito", "Mapa del mundo", "Volver al mapa del distrito",
                    "Men\u00fa r\u00e1pido", "Cerrar men\u00fa", "Cerrar el men\u00fa del mapa",
                    "Acercar", "Alejar", "Centrar en Kat", "Seleccionar distrito"},
            {"Monde", "Quartier", "Carte du monde", "Revenir \u00e0 la carte du quartier",
                    "Menu rapide", "Fermer le menu", "Fermer le menu de la carte",
                    "Agrandir", "R\u00e9duire", "Centrer sur Kat", "Choisir un quartier"},
            {"Mundo", "Distrito", "Mapa-m\u00fandi", "Voltar ao mapa do distrito",
                    "Menu r\u00e1pido", "Fechar menu", "Fechar o menu do mapa",
                    "Aumentar zoom", "Diminuir zoom", "Centralizar em Kat", "Selecionar distrito"},
            {"Welt", "Bezirk", "Weltkarte", "Zur Bezirkskarte zur\u00fcck",
                    "Schnellmen\u00fc", "Men\u00fc schlie\u00dfen", "Kartenmen\u00fc schlie\u00dfen",
                    "Vergr\u00f6\u00dfern", "Verkleinern", "Auf Kat zentrieren", "Bezirk ausw\u00e4hlen"},
            {"Mondo", "Distretto", "Mappa del mondo", "Torna alla mappa del distretto",
                    "Menu rapido", "Chiudi menu", "Chiudi il menu della mappa",
                    "Ingrandisci", "Riduci", "Centra su Kat", "Seleziona distretto"},
            {"\u4e16\u754c", "\u5730\u533a", "\u4e16\u754c\u30de\u30c3\u30d7", "\u5730\u533a\u30de\u30c3\u30d7\u306b\u623b\u308b",
                    "\u30af\u30a4\u30c3\u30af\u30e1\u30cb\u30e5\u30fc", "\u30e1\u30cb\u30e5\u30fc\u3092\u9589\u3058\u308b", "\u30de\u30c3\u30d7\u30e1\u30cb\u30e5\u30fc\u3092\u9589\u3058\u308b",
                    "\u62e1\u5927", "\u7e2e\u5c0f", "\u30ad\u30c8\u30a5\u30f3\u3092\u4e2d\u5fc3\u306b\u8868\u793a", "\u5730\u533a\u3092\u9078\u629e"},
    };

    String mapNav(MapNav action) {
        return MAP_NAV[ordinal()][action.ordinal()];
    }

    enum MapGuide {
        MENU, WORLD, DISTRICT, GAME_MAP, MARKERS, INSPECT, HELD, FOLLOWING, REFRESH, CLOSE
    }

    private static final String[][] MAP_GUIDE = {
            {"Quick map menu.", "World map. Drag to browse, then use Select to enter a district.",
                    "District map. Use Inspect markers to choose a waypoint.", "Game map.",
                    "Markers", "Inspect markers in this map view",
                    "Map held", "Following Kat", "Refresh", "Close"},
            {"Men\u00fa r\u00e1pido del mapa.", "Mapa del mundo. Arrastra para explorar y usa Seleccionar distrito para entrar.",
                    "Mapa del distrito. Usa Ver marcadores para elegir un punto de ruta.", "Mapa del juego.",
                    "Marcadores", "Ver marcadores de este mapa",
                    "Mapa fijo", "Siguiendo a Kat", "Actualizar", "Cerrar"},
            {"Menu rapide de la carte.", "Carte du monde. Faites glisser la carte, puis utilisez Choisir un quartier pour y acc\u00e9der.",
                    "Carte du quartier. Utilisez Voir les rep\u00e8res pour choisir un point de passage.", "Carte du jeu.",
                    "Rep\u00e8res", "Voir les rep\u00e8res de cette carte",
                    "Carte fixe", "Suivi de Kat", "Actualiser", "Fermer"},
            {"Menu r\u00e1pido do mapa.", "Mapa-m\u00fandi. Arraste para navegar e use Selecionar distrito para entrar.",
                    "Mapa do distrito. Use Ver marcadores para escolher um ponto de rota.", "Mapa do jogo.",
                    "Marcadores", "Ver marcadores deste mapa",
                    "Mapa fixo", "Seguindo Kat", "Atualizar", "Fechar"},
            {"Karten-Schnellmen\u00fc.", "Weltkarte. Zum Erkunden ziehen, dann mit Bezirk ausw\u00e4hlen einen Bezirk \u00f6ffnen.",
                    "Bezirkskarte. Unter Markierungen ansehen einen Wegpunkt ausw\u00e4hlen.", "Spielkarte.",
                    "Markierungen", "Markierungen auf dieser Karte ansehen",
                    "Karte fixiert", "Folgt Kat", "Aktualisieren", "Schlie\u00dfen"},
            {"Menu rapido della mappa.", "Mappa del mondo. Trascina per esplorare, poi usa Seleziona distretto per entrare.",
                    "Mappa del distretto. Usa Vedi indicatori per scegliere un punto di percorso.", "Mappa di gioco.",
                    "Indicatori", "Vedi gli indicatori di questa mappa",
                    "Mappa fissa", "Segue Kat", "Aggiorna", "Chiudi"},
            {"\u30de\u30c3\u30d7\u306e\u30af\u30a4\u30c3\u30af\u30e1\u30cb\u30e5\u30fc\u3002", "\u4e16\u754c\u30de\u30c3\u30d7\u3002\u30c9\u30e9\u30c3\u30b0\u3057\u3066\u79fb\u52d5\u3057\u3001\u5730\u533a\u3092\u9078\u629e\u3057\u3066\u958b\u304d\u307e\u3059\u3002",
                    "\u5730\u533a\u30de\u30c3\u30d7\u3002\u30de\u30fc\u30ab\u30fc\u3092\u8868\u793a\u3057\u3066\u3001\u76ee\u7684\u5730\u3092\u9078\u3073\u307e\u3059\u3002", "\u30b2\u30fc\u30e0\u5185\u306e\u30de\u30c3\u30d7\u3002",
                    "\u30de\u30fc\u30ab\u30fc", "\u3053\u306e\u30de\u30c3\u30d7\u306e\u30de\u30fc\u30ab\u30fc\u3092\u8868\u793a",
                    "\u30de\u30c3\u30d7\u56fa\u5b9a\u4e2d", "\u30ad\u30c8\u30a5\u30f3\u3092\u8ffd\u5f93\u4e2d", "\u66f4\u65b0", "\u9589\u3058\u308b"},
    };

    String mapGuide(MapGuide label) {
        return MAP_GUIDE[ordinal()][label.ordinal()];
    }

    enum MapWaypoint {
        CLEAR_SHORT, CLEAR, UNAVAILABLE, CLEARING, SETTING, CLEARED, SET, NO_MARKER, CLEAR_FAILED, SET_FAILED
    }

    private static final String[][] MAP_WAYPOINT = {
            {"Clear", "Clear waypoint", "Waypoint unavailable",
                    "Clearing waypoint\u2026", "Setting waypoint\u2026",
                    "Waypoint cleared", "Waypoint set", "No marker here",
                    "Could not clear waypoint", "Could not set waypoint"},
            {"Borrar", "Borrar punto de ruta", "Punto de ruta no disponible",
                    "Borrando punto de ruta\u2026", "Marcando punto de ruta\u2026",
                    "Punto de ruta borrado", "Punto de ruta marcado", "No hay ning\u00fan marcador aqu\u00ed",
                    "No se pudo borrar el punto de ruta", "No se pudo marcar el punto de ruta"},
            {"Effacer", "Effacer le point de passage", "Point de passage indisponible",
                    "Effacement du point de passage\u2026", "D\u00e9finition du point de passage\u2026",
                    "Point de passage effac\u00e9", "Point de passage d\u00e9fini", "Aucun rep\u00e8re ici",
                    "Impossible d\u2019effacer le point de passage", "Impossible de d\u00e9finir le point de passage"},
            {"Limpar", "Limpar ponto de rota", "Ponto de rota indispon\u00edvel",
                    "Limpando ponto de rota\u2026", "Marcando ponto de rota\u2026",
                    "Ponto de rota removido", "Ponto de rota marcado", "N\u00e3o h\u00e1 marcador aqui",
                    "N\u00e3o foi poss\u00edvel limpar o ponto de rota", "N\u00e3o foi poss\u00edvel marcar o ponto de rota"},
            {"L\u00f6schen", "Wegpunkt l\u00f6schen", "Wegpunkt nicht verf\u00fcgbar",
                    "Wegpunkt wird gel\u00f6scht\u2026", "Wegpunkt wird gesetzt\u2026",
                    "Wegpunkt gel\u00f6scht", "Wegpunkt gesetzt", "Keine Markierung hier",
                    "Wegpunkt konnte nicht gel\u00f6scht werden", "Wegpunkt konnte nicht gesetzt werden"},
            {"Rimuovi", "Rimuovi punto di percorso", "Punto di percorso non disponibile",
                    "Rimozione del punto di percorso\u2026", "Impostazione del punto di percorso\u2026",
                    "Punto di percorso rimosso", "Punto di percorso impostato", "Nessun indicatore qui",
                    "Impossibile rimuovere il punto di percorso", "Impossibile impostare il punto di percorso"},
            {"\u89e3\u9664", "\u76ee\u7684\u5730\u3092\u89e3\u9664", "\u76ee\u7684\u5730\u3092\u5229\u7528\u3067\u304d\u307e\u305b\u3093",
                    "\u76ee\u7684\u5730\u3092\u89e3\u9664\u3057\u3066\u3044\u307e\u3059\u2026", "\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3057\u3066\u3044\u307e\u3059\u2026",
                    "\u76ee\u7684\u5730\u3092\u89e3\u9664\u3057\u307e\u3057\u305f", "\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3057\u307e\u3057\u305f", "\u3053\u3053\u306b\u30de\u30fc\u30ab\u30fc\u306f\u3042\u308a\u307e\u305b\u3093",
                    "\u76ee\u7684\u5730\u3092\u89e3\u9664\u3067\u304d\u307e\u305b\u3093\u3067\u3057\u305f", "\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3067\u304d\u307e\u305b\u3093\u3067\u3057\u305f"},
    };

    String mapWaypoint(MapWaypoint label) {
        return MAP_WAYPOINT[ordinal()][label.ordinal()];
    }

    // Order: prefix, definite/uncertain zero, definite one/many, uncertain one/many,
    // display cap, ambiguity and truncation. Each entry is a full sentence.
    private static final String[][] INSPECTOR_SUMMARY = {
            {"Map snapshot.", "No markers in view.", "No confirmed markers in view.",
                    "1 marker in view.", "%d markers in view.", "At least 1 marker in view.",
                    "At least %d markers in view.", "Showing the first %d.",
                    "Some markers could not be identified reliably.", "The game's marker list is incomplete."},
            {"Vista del mapa.", "No hay marcadores visibles.", "No hay marcadores confirmados en esta vista.",
                    "Hay 1 marcador visible.", "Hay %d marcadores visibles.", "Hay al menos 1 marcador visible.",
                    "Hay al menos %d marcadores visibles.", "Se muestran los primeros %d.",
                    "No se pudieron identificar algunos marcadores con certeza.", "La lista de marcadores del juego está incompleta."},
            {"Vue de la carte.", "Aucun repère visible.", "Aucun repère confirmé dans cette vue.",
                    "1 repère visible.", "%d repères visibles.", "Au moins 1 repère visible.",
                    "Au moins %d repères visibles.", "Seuls les %d premiers sont affichés.",
                    "Certains repères n’ont pas pu être identifiés avec certitude.", "La liste des repères du jeu est incomplète."},
            {"Imagem do mapa.", "Nenhum marcador visível.", "Nenhum marcador confirmado nesta imagem.",
                    "1 marcador visível.", "%d marcadores visíveis.", "Pelo menos 1 marcador visível.",
                    "Pelo menos %d marcadores visíveis.", "Apenas os %d primeiros são exibidos.",
                    "Não foi possível identificar alguns marcadores com segurança.", "A lista de marcadores do jogo está incompleta."},
            {"Kartenansicht.", "Keine Markierungen sichtbar.", "Keine bestätigten Markierungen in dieser Ansicht.",
                    "1 Markierung sichtbar.", "%d Markierungen sichtbar.", "Mindestens 1 Markierung sichtbar.",
                    "Mindestens %d Markierungen sichtbar.", "Die ersten %d werden angezeigt.",
                    "Einige Markierungen konnten nicht eindeutig erkannt werden.", "Die Markierungsliste des Spiels ist unvollständig."},
            {"Vista della mappa.", "Nessun indicatore visibile.", "Nessun indicatore confermato in questa vista.",
                    "1 indicatore visibile.", "%d indicatori visibili.", "Almeno 1 indicatore visibile.",
                    "Almeno %d indicatori visibili.", "Sono mostrati solo i primi %d.",
                    "Non è stato possibile identificare con certezza alcuni indicatori.", "L’elenco degli indicatori del gioco è incompleto."},
            {"マップの表示。", "表示範囲にマーカーはありません。", "表示範囲に確認済みのマーカーはありません。",
                    "マーカーが1個表示されています。", "マーカーが%d個表示されています。", "マーカーが少なくとも1個表示されています。",
                    "マーカーが少なくとも%d個表示されています。", "最初の%d個を表示しています。",
                    "一部のマーカーを特定できませんでした。", "ゲームのマーカー一覧は不完全です。"},
    };

    String inspectorSummary(int visible, int shown, boolean ambiguous, boolean truncated) {
        String[] copy = INSPECTOR_SUMMARY[ordinal()];
        boolean partial = ambiguous || truncated;
        int count = visible == 0 ? (partial ? 2 : 1) : (partial ? 5 : 3) + (visible == 1 ? 0 : 1);
        StringBuilder result = new StringBuilder(copy[0]).append(' ')
                .append(String.format(java.util.Locale.ROOT, copy[count], visible));
        if (visible > shown) result.append(' ').append(String.format(java.util.Locale.ROOT, copy[7], shown));
        if (ambiguous) result.append(' ').append(copy[8]);
        if (truncated) result.append(' ').append(copy[9]);
        return result.toString();
    }

    // Visual grid cells in reading order; complete phrases allow natural word order.
    private static final String[][] INSPECTOR_ROW = {
            {"Marker %d: %s", "Set waypoint for Marker %d: %s",
                    "upper left", "upper center", "upper right", "middle left", "middle center",
                    "middle right", "lower left", "lower center", "lower right"},
            {"Marcador %d: %s", "Marcar punto de ruta en el marcador %d: %s",
                    "arriba a la izquierda", "arriba en el centro", "arriba a la derecha", "centro a la izquierda", "centro",
                    "centro a la derecha", "abajo a la izquierda", "abajo en el centro", "abajo a la derecha"},
            {"Repère %d : %s", "Définir un point de passage pour le repère %d : %s",
                    "en haut à gauche", "en haut au centre", "en haut à droite", "au milieu à gauche", "au centre",
                    "au milieu à droite", "en bas à gauche", "en bas au centre", "en bas à droite"},
            {"Marcador %d: %s", "Marcar ponto de rota no marcador %d: %s",
                    "no alto à esquerda", "no alto ao centro", "no alto à direita", "no meio à esquerda", "no centro",
                    "no meio à direita", "embaixo à esquerda", "embaixo ao centro", "embaixo à direita"},
            {"Markierung %d: %s", "Wegpunkt für Markierung %d setzen: %s",
                    "oben links", "oben mittig", "oben rechts", "mittig links", "in der Mitte",
                    "mittig rechts", "unten links", "unten mittig", "unten rechts"},
            {"Indicatore %d: %s", "Imposta un punto di percorso per l’indicatore %d: %s",
                    "in alto a sinistra", "in alto al centro", "in alto a destra", "al centro a sinistra", "al centro",
                    "al centro a destra", "in basso a sinistra", "in basso al centro", "in basso a destra"},
            {"マーカー%d：%s", "マーカー%dを目的地に設定：%s",
                    "左上", "上中央", "右上", "中央左", "中央", "中央右", "左下", "下中央", "右下"},
    };

    String inspectorRow(int number, int cell, boolean actionable) {
        String[] copy = INSPECTOR_ROW[ordinal()];
        return String.format(java.util.Locale.ROOT, copy[actionable ? 1 : 0], number, copy[2 + cell]);
    }

    enum InspectorFeedback { NOT_VISIBLE, UNAVAILABLE, SETTING, SET, NOT_CONFIRMED, NO_SNAPSHOT }

    private static final String[][] INSPECTOR_FEEDBACK = {
            {"That marker is not confirmed in view. Try Refresh.",
                    "Waypoint unavailable for this marker. Try Refresh.",
                    "Setting waypoint.",
                    "Waypoint set.",
                    "Waypoint not confirmed. Try Refresh.",
                    "Marker data unavailable for this frame. Try Refresh."},
            {"No se pudo confirmar que el marcador est\u00e9 visible. Prueba a actualizar.",
                    "Punto de ruta no disponible para este marcador. Prueba a actualizar.",
                    "Marcando punto de ruta.",
                    "Punto de ruta marcado.",
                    "No se confirm\u00f3 el punto de ruta. Prueba a actualizar.",
                    "Datos de marcadores no disponibles en esta imagen. Prueba a actualizar."},
            {"Impossible de confirmer que le rep\u00e8re est visible. Essayez d\u2019actualiser.",
                    "Point de passage indisponible pour ce rep\u00e8re. Essayez d\u2019actualiser.",
                    "D\u00e9finition du point de passage.",
                    "Point de passage d\u00e9fini.",
                    "Point de passage non confirm\u00e9. Essayez d\u2019actualiser.",
                    "Les rep\u00e8res de cette image sont indisponibles. Essayez d\u2019actualiser."},
            {"N\u00e3o foi poss\u00edvel confirmar que o marcador est\u00e1 vis\u00edvel. Tente atualizar.",
                    "Ponto de rota indispon\u00edvel para este marcador. Tente atualizar.",
                    "Marcando ponto de rota.",
                    "Ponto de rota marcado.",
                    "Ponto de rota n\u00e3o confirmado. Tente atualizar.",
                    "Os marcadores desta imagem est\u00e3o indispon\u00edveis. Tente atualizar."},
            {"Die Markierung ist nicht sicher sichtbar. Versuche, die Ansicht zu aktualisieren.",
                    "F\u00fcr diese Markierung ist kein Wegpunkt verf\u00fcgbar. Versuche, die Ansicht zu aktualisieren.",
                    "Wegpunkt wird gesetzt.",
                    "Wegpunkt gesetzt.",
                    "Wegpunkt nicht best\u00e4tigt. Versuche, die Ansicht zu aktualisieren.",
                    "F\u00fcr dieses Bild sind keine Markierungsdaten verf\u00fcgbar. Versuche, die Ansicht zu aktualisieren."},
            {"Impossibile confermare che l\u2019indicatore sia visibile. Prova ad aggiornare.",
                    "Punto di percorso non disponibile per questo indicatore. Prova ad aggiornare.",
                    "Impostazione del punto di percorso.",
                    "Punto di percorso impostato.",
                    "Punto di percorso non confermato. Prova ad aggiornare.",
                    "I dati degli indicatori non sono disponibili per questa immagine. Prova ad aggiornare."},
            {"\u30de\u30fc\u30ab\u30fc\u304c\u8868\u793a\u3055\u308c\u3066\u3044\u308b\u3053\u3068\u3092\u78ba\u8a8d\u3067\u304d\u307e\u305b\u3093\u3002\u66f4\u65b0\u3057\u3066\u304f\u3060\u3055\u3044\u3002",
                    "\u3053\u306e\u30de\u30fc\u30ab\u30fc\u306b\u306f\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3067\u304d\u307e\u305b\u3093\u3002\u66f4\u65b0\u3057\u3066\u304f\u3060\u3055\u3044\u3002",
                    "\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3057\u3066\u3044\u307e\u3059\u3002",
                    "\u76ee\u7684\u5730\u3092\u8a2d\u5b9a\u3057\u307e\u3057\u305f\u3002",
                    "\u76ee\u7684\u5730\u3092\u78ba\u8a8d\u3067\u304d\u307e\u305b\u3093\u3067\u3057\u305f\u3002\u66f4\u65b0\u3057\u3066\u304f\u3060\u3055\u3044\u3002",
                    "\u3053\u306e\u30d5\u30ec\u30fc\u30e0\u306e\u30de\u30fc\u30ab\u30fc\u30c7\u30fc\u30bf\u306f\u5229\u7528\u3067\u304d\u307e\u305b\u3093\u3002\u66f4\u65b0\u3057\u3066\u304f\u3060\u3055\u3044\u3002"},
    };

    String inspectorFeedback(InspectorFeedback label) {
        return INSPECTOR_FEEDBACK[ordinal()][label.ordinal()];
    }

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
