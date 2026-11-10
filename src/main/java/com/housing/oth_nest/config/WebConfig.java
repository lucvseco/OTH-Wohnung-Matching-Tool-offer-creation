package com.housing.oth_nest.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(UploadProperties.class)
public class WebConfig implements WebMvcConfigurer {

    private final UploadProperties uploads;

    public WebConfig(UploadProperties uploads) {
        this.uploads = uploads;
    }

    //CORS is configured in security.SecurityConfig, it has to run before the login check

    //serves the saved offer photos, e.g. /uploads/<file> from the app.uploads.dir folder
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = uploads.directory().toUri().toString();
        if (!location.endsWith("/")) {
            location += "/";
        }
        registry.addResourceHandler(uploads.urlPath() + "/**")
                .addResourceLocations(location);
    }
}
