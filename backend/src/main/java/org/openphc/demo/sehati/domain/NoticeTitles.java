package org.openphc.demo.sehati.domain;

import java.util.Map;

/**
 * A friendly inbox title per known CCE intelligence action id (CAP-6): the Stage 3 PATIENT_APP actions and the
 * Sehati notices of the journey event contract. Any other action falls back to the payload text.
 */
public final class NoticeTitles {

    static final Map<String, String> BY_ACTION = Map.ofEntries(
            // Stage 3 (cluster hospital) actions live today
            Map.entry("upward-referral-sehati", "Your hospital appointment"),
            Map.entry("check-in-overdue-sehati", "Reminder: please attend your hospital appointment"),
            Map.entry("lab-result-sehati", "Your hospital lab results are ready"),
            Map.entry("medication-dispensed-sehati", "Your hospital medicines are ready"),
            Map.entry("downward-referral-sehati", "Your PHC follow-up appointment"),
            // Stage 1-2 (outreach and PHC) actions of the journey event contract (PlanDefinition in E05)
            Map.entry("phc-referral-sehati", "You have been referred to your PHC"),
            Map.entry("phc-lab-result-sehati", "Your lab results are ready"),
            Map.entry("phc-dispensed-sehati", "Your medicines: how to take them"),
            Map.entry("phc-follow-up-sehati", "Your PHC follow-up visit is booked"),
            Map.entry("phc-checkin-overdue-sehati", "Reminder: please visit your PHC"),
            Map.entry("phc-follow-up-overdue-sehati", "Reminder: your PHC follow-up visit is due"));

    static final String FALLBACK = "New notice from your care team";
    static final int MAX_TITLE = 200;

    private NoticeTitles() {
    }

    public static String title(String actionId, String text) {
        String known = actionId == null ? null : BY_ACTION.get(actionId);
        if (known != null) {
            return known;
        }
        if (text == null || text.isBlank()) {
            return FALLBACK;
        }
        String t = text.strip();
        return t.length() <= MAX_TITLE ? t : t.substring(0, MAX_TITLE - 1) + "…";
    }
}
