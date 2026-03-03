package io.github.ljj7kr.reactive.resilience4j.controller

import io.github.ljj7kr.reactive.resilience4j.dto.ApiRequest
import io.github.ljj7kr.reactive.resilience4j.dto.ApiResponse
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiControllerIntegrationTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Autowired
    private lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    companion object {
        lateinit var mockBackEnd: MockWebServer
        val retryCounter = AtomicInteger(0)

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            mockBackEnd = MockWebServer()
            mockBackEnd.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val body = request.body.readUtf8()
                    println("MOCK_WEB_SERVER_DISPATCH: Received request with body: $body")
                    return when {
                        // [정상 흐름 (Happy Path)]
                        // 어떠한 에러 없이 외부 API가 200 OK를 반환하는 시나리오
                        body.contains("TEST-HAPPY") -> MockResponse().setResponseCode(200).setBody("MOCK_SUCCESS")
                            .addHeader("Content-Type", "application/json")
                        
                        // [재시도 흐름 (Retry Path)]
                        // 설정값 영향: `resilience4j.retry.instances.externalApi.maxAttempts: 3`
                        // 첫 번째, 두 번째 요청에서는 500 에러를 반환하여 의도적으로 실패를 유도
                        // 설정된 maxAttempts(3)에 의해 세 번째 요청이 들어오면 200 OK 성공 응답을 반환하여
                        // Retry 로직이 정상적으로 동작하여 성공으로 복구되는지 확인
                        body.contains("TEST-RETRY") -> {
                            val attempt = retryCounter.incrementAndGet()
                            if (attempt <= 2) {
                                MockResponse().setResponseCode(500)
                            } else {
                                MockResponse().setResponseCode(200).setBody("MOCK_RECOVERED")
                                    .addHeader("Content-Type", "application/json")
                            }
                        }

                        // [폴백 흐름 (Fallback Path)]
                        // 항상 500 에러를 반환하여 재시도(Retry)를 모두 소진시키고 실패하게 만듬
                        // 최종적으로 서비스 계층의 Programmatic Fallback 로직이 동작하는지 확인
                        body.contains("TEST-FALLBACK") -> MockResponse().setResponseCode(500)
                        
                        // [서킷 브레이커 흐름 (Circuit Breaker Path)]
                        // 항상 500 에러를 반환하여 서킷 브레이커의 실패율을 올리는 데 사용
                        body.contains("CB-") -> MockResponse().setResponseCode(500)
                        
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            mockBackEnd.start()
            
            registry.add("external-api.url") {
                "http://localhost:${mockBackEnd.port}"
            }
        }

        @JvmStatic
        @AfterAll
        fun tearDown() {
            mockBackEnd.shutdown()
        }
    }

    @BeforeEach
    fun resetCircuitBreaker() {
        // Find correct mock server config
        val circuitBreaker = circuitBreakerRegistry.circuitBreaker("externalApi")
        circuitBreaker.transitionToClosedState()
        retryCounter.set(0)
    }

    @Test
    fun `should process request successfully on happy path`() {
        // [테스트 시나리오: 외부 API 정상 응답]
        // MockWebServer가 설정된 "TEST-HAPPY" 조건에 따라 200 OK를 반환
        // 재시도(Retry)나 서킷 브레이커(Circuit Breaker)의 개입 없이 정상적으로 SUCCESS 상태로 처리되는지 검증
        val request = ApiRequest(referenceId = "TEST-HAPPY", data = "Happy Path Data")

        webTestClient.post()
            .uri("/api/process")
            .bodyValue(request)
            .exchange()
            .expectStatus().isOk
            .expectBody(ApiResponse::class.java)
            .consumeWith { response ->
                val apiResponse = response.responseBody
                assertNotNull(apiResponse)
                assertEquals("TEST-HAPPY", apiResponse?.referenceId)
                assertEquals("SUCCESS", apiResponse?.status)
                assertEquals("External result: MOCK_SUCCESS", apiResponse?.message)
            }
    }

    @Test
    fun `should trigger retry and succeed when external API fails initially but succeeds later`() {
        // [테스트 시나리오: 재시도(Retry) 복구 성공]
        // MockWebServer가 처음 두 번의 호출은 500 에러를 반환하고, 세 번째 호출에서 200 OK를 반환
        // Resilience4j Retry 컴포넌트가 실패를 감지하고 설정된 waitDuration 간격으로 다시 호출하는지 검증
        // 결과: 최종적으로 세 번째에 성공하여 DB 및 응답이 SUCCESS로 마킹
        val request = ApiRequest(referenceId = "TEST-RETRY", data = "Retry Data")

        webTestClient.post()
            .uri("/api/process")
            .bodyValue(request)
            .exchange()
            .expectStatus().isOk
            .expectBody(ApiResponse::class.java)
            .consumeWith { response ->
                val apiResponse = response.responseBody
                assertNotNull(apiResponse)
                assertEquals("TEST-RETRY", apiResponse?.referenceId)
                assertEquals("SUCCESS", apiResponse?.status)
                assertEquals("External result: MOCK_RECOVERED", apiResponse?.message)
            }
    }

    @Test
    fun `should trigger fallback when external API fails repeatedly`() {
        // [테스트 시나리오: 최대 재시도 후 폴백(Fallback) 동작]
        // MockWebServer가 항상 500 에러를 반환하도록 설계된 "TEST-FALLBACK" 요청을 보냄
        // 1번의 원본 요청 + 2번의 재시도(총 3회 시도) 후에도 실패하면 예외가 상위(Service 단)로 전파되고,
        // Service 단의 Programmatic Fallback(try-catch 방식)이 개입하여 처리되는지 검증
        // 결과: 응답 상태 코드는 200 OK로 반환되지만 내부 status 필드는 SUCCESS_WITH_FALLBACK으로 마킹
        val request = ApiRequest(referenceId = "TEST-FALLBACK", data = "Fallback Data")

        webTestClient.post()
            .uri("/api/process")
            .bodyValue(request)
            .exchange()
            .expectStatus().isOk
            .expectBody(ApiResponse::class.java)
            .consumeWith { response ->
                val apiResponse = response.responseBody
                assertNotNull(apiResponse)
                assertEquals("TEST-FALLBACK", apiResponse?.referenceId)
                assertEquals("SUCCESS_WITH_FALLBACK", apiResponse?.status)
                assertEquals("External result: FALLBACK_SUCCESS", apiResponse?.message)
            }
    }

    @Test
    fun `should open circuit breaker after multiple failures`() {
        // [테스트 시나리오: 다수의 실패로 인한 서킷 브레이커 OPEN 확정 및 Fail-Fast 응답]
        // 어플리케이션 설정 (application.yaml):
        // failureRateThreshold: 50 (실패율 50% 이상 시 Open)
        // minimumNumberOfCalls: 5 (최소 5번의 통계가 수집되어야 Open 판단 시작)
        // maxAttempts: 3 (Retry 설정. 1개의 WebTestClient 요청당 MockWebServer에 총 3번의 실패된 HTTP Call 기록됨)

        // 첫 번째 API 요청: MockServer에 3번의 실패 기록을 쌓음 (전체 누적 3건)
        // 아직 minimumNumberOfCalls(5) 미만이므로 Circuit Breaker는 CLOSED 상태
        webTestClient.post().uri("/api/process")
            .bodyValue(ApiRequest("CB-1", "Data 1"))
            .exchange()

        // 두 번째 API 요청: MockServer에 3번의 실패 기록을 더 쌓음
        // (전체 누적 6건 > minimumNumberOfCalls(5), 100% 실패율 > threshold(50%))
        // 이 요청이 종료되는 시점에 Circuit Breaker의 상태가 OPEN으로 전환되어야 함
        webTestClient.post().uri("/api/process")
            .bodyValue(ApiRequest("CB-2", "Data 2"))
            .exchange()

        val cb = circuitBreakerRegistry.circuitBreaker("externalApi")
        assertEquals(CircuitBreaker.State.OPEN, cb.state)

        // 세 번째 API 요청: 더이상 MockWebServer로 실제 HTTP 통신을 하지 않고 (Fail-Fast),
        // 곧바로 CallNotPermittedException 예외가 발생
        // 이 예외 또한 Service 단의 Programmatic Fallback 로직에 잡혀 SUCCESS_WITH_FALLBACK 상태로 복구되는지 검증
        webTestClient.post()
            .uri("/api/process")
            .bodyValue(ApiRequest("CB-OPEN", "CB is Open Data"))
            .exchange()
            .expectStatus().isOk
            .expectBody(ApiResponse::class.java)
            .consumeWith { response ->
                val apiResponse = response.responseBody
                assertNotNull(apiResponse)
                assertEquals("CB-OPEN", apiResponse?.referenceId)
                assertEquals("SUCCESS_WITH_FALLBACK", apiResponse?.status)
            }
    }
}
