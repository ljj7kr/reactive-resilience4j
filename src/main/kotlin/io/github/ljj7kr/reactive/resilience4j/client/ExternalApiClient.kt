package io.github.ljj7kr.reactive.resilience4j.client

import io.github.ljj7kr.reactive.resilience4j.dto.ApiRequest
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import io.github.resilience4j.retry.annotation.Retry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono

@Component
class ExternalApiClient(
    private val webClient: WebClient
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @CircuitBreaker(name = "externalApi")
    @Retry(name = "externalApi")
    fun postData(request: ApiRequest): Mono<String> {
        log.info("Calling external API for referenceId: {}", request.referenceId)
        return webClient.post()
            .uri("/api/external")
            .bodyValue(request)
            .retrieve()
            .bodyToMono<String>()
    }
}
