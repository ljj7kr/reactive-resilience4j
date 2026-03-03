package io.github.ljj7kr.reactive.resilience4j.dto

data class ApiResponse(
    val id: Long?,
    val referenceId: String,
    val status: String,
    val message: String
)
