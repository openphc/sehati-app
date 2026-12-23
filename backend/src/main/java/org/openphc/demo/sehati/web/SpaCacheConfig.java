package org.openphc.demo.sehati.web;

import jakarta.servlet.Filter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

/**
 * The SPA's page ({@code /}, {@code index.html} and its client-side routes) is sent with {@code Cache-Control:
 * no-cache}: without it a browser may keep using an old page, and with it the old app bundle, after a new Sehati
 * is deployed. The bundles themselves have content-hashed names.
 */
@Configuration
public class SpaCacheConfig {

    @Bean
    FilterRegistrationBean<Filter> spaNoCache() {
        Filter filter = (req, res, chain) -> {
            ((jakarta.servlet.http.HttpServletResponse) res).setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
            chain.doFilter(req, res);
        };
        FilterRegistrationBean<Filter> reg = new FilterRegistrationBean<>(filter);
        reg.addUrlPatterns("/", "/index.html", "/login", "/notices", "/notices/*");
        reg.setName("spaNoCache");
        return reg;
    }
}
