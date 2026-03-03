package io.github.ljj7kr.reactive.resilience4j.controller

import io.github.ljj7kr.reactive.resilience4j.dto.ApiRequest
import io.github.ljj7kr.reactive.resilience4j.dto.ApiResponse
import io.github.ljj7kr.reactive.resilience4j.service.ApiOrchestrationService
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api")
class ApiController(
    private val apiOrchestrationService: ApiOrchestrationService
) {

    @PostMapping("/process")
    suspend fun process(@RequestBody request: ApiRequest): ApiResponse {
        return apiOrchestrationService.processRequest(request)
    }
}
