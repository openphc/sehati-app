package org.openphc.demo.sehati.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Serves the SPA's index.html for "/" and its client-side routes (AD-1), with a {@code <base href>} for where Sehati
 * is served: "/" or a sub-path such as "/sehati/" (SEHATI_BASE_PATH). The PWA is built with relative URLs, so its
 * assets, API calls, service worker and router all follow that base; one image serves either.
 */
@Controller
public class SpaController {

    private volatile String index;   // the built index.html, read once

    @GetMapping({"/", "/index.html", "/login", "/notices", "/notices/{id}"})
    public ResponseEntity<String> spa(HttpServletRequest request) {
        String html = index();
        if (html == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_PLAIN)
                    .body("The PWA is not in this build (built with -PskipFrontend)");
        }
        String base = request.getContextPath() + "/";
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(withBase(html, base));
    }

    /** Puts {@code <base href="...">} first in {@code <head>}, before anything with a relative URL. */
    static String withBase(String html, String base) {
        String tag = "<base href=\"" + base.replace("\"", "%22") + "\" />";
        int head = html.indexOf("<head>");
        return head < 0 ? tag + html : html.substring(0, head + 6) + tag + html.substring(head + 6);
    }

    private String index() {
        String html = index;
        if (html == null) {
            ClassPathResource resource = new ClassPathResource("static/index.html");
            if (!resource.exists()) {
                return null;
            }
            try (InputStream in = resource.getInputStream()) {
                html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read static/index.html", e);
            }
            index = html;
        }
        return html;
    }
}
