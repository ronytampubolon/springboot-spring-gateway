package com.ronytampubolon.gateway.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
@Slf4j
public class GatewayConfig {
    // WebClient for calling Auth Service
    @Bean
    @LoadBalanced
    public WebClient.Builder webClientBuilder() {
        return WebClient.builder();
    }

    // Custom filter to validate x-auth-token via Auth Service
    @Bean
    public GatewayFilter tokenAuthFilter(WebClient.Builder webClientBuilder) {
        return (exchange, chain) -> {
            String authToken = exchange.getRequest().getHeaders().getFirst("x-auth-token");
            // Skip validation for /auth/** routes (e.g., token generation)
            if (exchange.getRequest().getPath().toString().startsWith("/auth/")) {
                return chain.filter(exchange);
            }
            log.info("x-auth-token: {}", authToken);
            log.info("request url: {}", exchange.getRequest().getPath().toString());

            WebClient webClient = webClientBuilder.build();

            // Call Auth Service to validate token
            return webClient.get()
                    .uri("http://AUTH-SERVICE/auth/validate")
                    .header("x-auth-token", authToken)
                    .retrieve()
                    .toBodilessEntity()
                    .flatMap(response -> {
                        log.info("response code: {}", response.getStatusCode().value());
                        if (response.getStatusCode().is2xxSuccessful()) {

                            return chain.filter(exchange);
                        } else {
                            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                            return exchange.getResponse().setComplete();
                        }
                    })
                    .onErrorResume(e -> {
                        log.info("error: {}", e.getMessage());
                        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                        return exchange.getResponse().setComplete();
                    });
        };
    }

    // Route configuration using Eureka service IDs
    @Bean
    public RouteLocator routeLocator(RouteLocatorBuilder builder, GatewayFilter tokenAuthFilter) {
        return builder.routes()
                .route("auth_service", r -> r
                        .path("/auth/**")
                        .filters(f -> f.filter(tokenAuthFilter))
                        .uri("lb://AUTH-SERVICE")) // Route to Auth Service
                .route("catalog_service", r -> r
                        .path("/catalog/**")
                        .filters(f -> f.filter(tokenAuthFilter))
                        .uri("lb://CATALOG-SERVICE")) // Route to Catalog Service
                .build();
    }
}
