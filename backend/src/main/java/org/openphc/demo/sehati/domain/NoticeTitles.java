package org.openphc.demo.sehati.domain;

/**
 * The inbox title of a notice: the text CCE sends ({@code payload.contentString}, the intelligence action's title in
 * the protocol), so the protocol owns the wording of every alert and a new alert needs no change here. A text too long
 * for a title is cut, the full text staying the notice's body; no text at all gets {@link #FALLBACK}.
 */
public final class NoticeTitles {

    static final String FALLBACK = "New notice from your care team";
    static final int MAX_TITLE = 200;

    private NoticeTitles() {
    }

    public static String title(String text) {
        if (text == null || text.isBlank()) {
            return FALLBACK;
        }
        String t = text.strip();
        return t.length() <= MAX_TITLE ? t : t.substring(0, MAX_TITLE - 1) + "…";
    }
}
