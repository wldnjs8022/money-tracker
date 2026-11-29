package com.moneytracker.config;

import java.io.IOException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * When the built frontend is bundled into the jar (static/), the files are served as they are and
 * every other page path loads index.html, so the client router owns it (unknown paths, trailing
 * slashes and old bookmarks included). Paths under /api and paths that name a file (a dot in the
 * last segment) stay a 404. In development Vite serves the pages and proxies /api here.
 */
@Configuration
public class SpaConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            // Not cached: every page path resolves to index.html, so a cache keyed by path would grow
            // with each distinct URL anyone asks for.
            .resourceChain(false)
            .addResolver(new PathResourceResolver() {
                @Override
                protected Resource getResource(String path, Resource location) throws IOException {
                    Resource file = super.getResource(path, location);
                    if (file != null || !isPage(path)) return file;
                    return super.getResource("index.html", location);
                }
            });
    }

    static boolean isPage(String path) {
        if (path.equals("api") || path.startsWith("api/")) return false;
        String last = path.substring(path.lastIndexOf('/') + 1);
        return !last.contains(".");
    }
}
