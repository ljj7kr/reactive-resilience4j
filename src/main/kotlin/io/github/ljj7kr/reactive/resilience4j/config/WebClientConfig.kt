package io.github.ljj7kr.reactive.resilience4j.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.reactive.function.client.WebClient

@Configuration
class WebClientConfig {

    @Bean
    fun webClient(@Value("\${external-api.url:http://localhost:8081}") baseUrl: String): WebClient {
        return WebClient.builder()
            .baseUrl(baseUrl)
            .build()
    }
}
