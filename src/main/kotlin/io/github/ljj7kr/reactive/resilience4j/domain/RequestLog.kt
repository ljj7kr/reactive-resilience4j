package io.github.ljj7kr.reactive.resilience4j.domain

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.LocalDateTime

@Table("request_log")
data class RequestLog(
    @Id
    val id: Long? = null,
    val referenceId: String,
    val requestData: String,
    var status: String,
    val createdAt: LocalDateTime = LocalDateTime.now()
)
