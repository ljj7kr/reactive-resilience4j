package io.github.ljj7kr.reactive.resilience4j

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class ReactiveResilience4jApplication

fun main(args: Array<String>) {
	runApplication<ReactiveResilience4jApplication>(*args)
}
