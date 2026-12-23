package org.openphc.demo.sehati.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** index.html gets a <base href> for where Sehati is served, first in <head>. */
class SpaControllerTest {

    private static final String INDEX = "<!doctype html><html><head><link rel=\"icon\" href=\"favicon.svg\"></head><body></body></html>";

    @Test
    void baseHrefFirstInHead_rootOrSubPath() {
        assertThat(SpaController.withBase(INDEX, "/"))
                .contains("<head><base href=\"/\" /><link rel=\"icon\"");
        assertThat(SpaController.withBase(INDEX, "/sehati/"))
                .contains("<head><base href=\"/sehati/\" /><link rel=\"icon\"");
    }

    @Test
    void noHead_baseFirst() {
        assertThat(SpaController.withBase("<p>x</p>", "/sehati/")).startsWith("<base href=\"/sehati/\" />");
    }
}
