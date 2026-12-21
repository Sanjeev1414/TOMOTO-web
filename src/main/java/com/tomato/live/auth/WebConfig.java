package com.tomato.live.auth;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final CurrentUserResolver currentUserResolver;

    public WebConfig(CurrentUserResolver currentUserResolver) {
        this.currentUserResolver = currentUserResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(currentUserResolver);
    }

    /** Page URLs of the React app: serve index.html so a browser refresh does not give 404. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String page : List.of("/login", "/ops", "/admin", "/admin/{tab}", "/cart", "/orders", "/orders/{id}", "/r/{id}", "/offers", "/help", "/profile")) {
            registry.addViewController(page).setViewName("forward:/index.html");
        }
    }
}
