package org.openphc.demo.sehati.web;

import java.io.Serializable;
import java.security.Principal;
import java.util.List;

/**
 * Who signed in: what they typed ({@code login}: a mobile number or a UPID) and the patients on the account, in
 * Raqeem's order. A UPID is an account of one; a mobile number can be a whole family's. The principal of the session;
 * which patient is being viewed is kept next to it ({@link PatientSession}).
 */
public record PatientAccount(String login, List<String> nationalIds) implements Principal, Serializable {

    public PatientAccount {
        nationalIds = List.copyOf(nationalIds);
        if (nationalIds.isEmpty()) {
            throw new IllegalArgumentException("An account has at least one patient");
        }
    }

    @Override
    public String getName() {
        return login;
    }
}
