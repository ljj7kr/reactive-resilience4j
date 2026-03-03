package io.github.ljj7kr.reactive.resilience4j.domain

import org.springframework.data.repository.kotlin.CoroutineCrudRepository

interface RequestLogRepository : CoroutineCrudRepository<RequestLog, Long> {
}
