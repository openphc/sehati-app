package org.openphc.demo.sehati.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * The one place that knows where the selected patient lives: the account's patients are the session's principal
 * ({@link PatientAccount}), the selection is a session attribute. Resolves {@link CurrentPatient} controller parameters.
 * Default selection: the account's first patient.
 */
@Component
public class PatientSession implements HandlerMethodArgumentResolver {

    static final String SELECTED = "sehati.selectedPatient";
    static final String CHOSEN = "sehati.patientChosen";

    /** The selection the request's session holds (the first patient when none, or one no longer on the account). */
    public CurrentPatient current(HttpServletRequest request) {
        PatientAccount account = account();
        HttpSession session = request.getSession(false);
        Object selected = session == null ? null : session.getAttribute(SELECTED);
        String nationalId = selected instanceof String s && account.nationalIds().contains(s)
                ? s : account.nationalIds().getFirst();
        boolean chosen = account.nationalIds().size() == 1
                || (session != null && Boolean.TRUE.equals(session.getAttribute(CHOSEN)));
        return new CurrentPatient(nationalId, account.nationalIds(), chosen);
    }

    /** Views another patient of the account; false (nothing changed) when the patient is not on it. */
    public boolean select(HttpServletRequest request, String nationalId) {
        if (!account().nationalIds().contains(nationalId)) {
            return false;
        }
        HttpSession session = request.getSession();
        session.setAttribute(SELECTED, nationalId);
        session.setAttribute(CHOSEN, Boolean.TRUE);
        return true;
    }

    /** At sign-in: a selection left from an earlier account in the same session does not carry over. */
    public void reset(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(SELECTED);
            session.removeAttribute(CHOSEN);
        }
    }

    private static PatientAccount account() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof PatientAccount account)) {
            throw new IllegalStateException("No signed-in patient account");   // /api/** is authenticated
        }
        return account;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return CurrentPatient.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        return current(webRequest.getNativeRequest(HttpServletRequest.class));
    }
}
