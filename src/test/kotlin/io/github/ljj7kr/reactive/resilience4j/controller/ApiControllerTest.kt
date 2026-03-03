package io.github.ljj7kr.reactive.resilience4j.controller

import io.github.ljj7kr.reactive.resilience4j.dto.ApiRequest
import io.github.ljj7kr.reactive.resilience4j.dto.ApiResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.reactive.server.WebTestClient

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiControllerTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Test
    fun `should process request and trigger fallback when external API is down`() {
        // [테스트 시나리오: 외부 API 서버가 다운되었을 때의 전체 흐름 검증]
        // 이 테스트는 별도의 MockWebServer 없이 실제 어플리케이션을 구동하여 진행
        // 현재 외부 API 서버(localhost:8081 등)가 띄워져 있지 않으므로 요청은 즉시 예외(ConnectionRefused)를 발생시킴
        
        // 설정값 영향 (application.yaml):
        // `resilience4j.retry.instances.externalApi.maxAttempts: 3`
        // 1번의 최초 실패 후 2번의 재시도를 수행하여 총 3번 시도하게 됨
        
        // 동작 흐름:
        // 1. /api/process 엔드포인트에 POST 요청을 보냅니다.
        // 2. Service 단에서 1차적으로 DB에 "PENDING" 상태로 로그를 저장
        // 3. WebClient를 통해 외부 API를 호출하지만 서버가 없어서 연결에 실패
        // 4. Resilience4j의 Retry Aspect가 실패를 감지하고 3번의 시도를 모두 재진행
        // 5. 3번 모두 실패하면 Service 단의 Programmatic Fallback 로직이 실행되어
        //    상태를 "SUCCESS_WITH_FALLBACK"으로 변경하고 DB에 업데이트
        val request = ApiRequest(referenceId = "TEST-1234", data = "Sample Data")

        webTestClient.post()
            .uri("/api/process")
            .bodyValue(request)
            .exchange()
            .expectStatus().isOk
            .expectBody(ApiResponse::class.java)
            .consumeWith { response ->
                val apiResponse = response.responseBody
                assertNotNull(apiResponse)
                assertEquals("TEST-1234", apiResponse?.referenceId)
                
                // 실제 호출이 실패하고 재시도를 모두 소진했으므로, Fallback 상태로 마킹되어야 함
                assertEquals("SUCCESS_WITH_FALLBACK", apiResponse?.status)
                assertEquals("External result: FALLBACK_SUCCESS", apiResponse?.message)
                
                // DB 트랜잭션이 롤백되지 않고 PENDING 상태에서 업데이트를 수행하여 ID가 정상적으로 존재함을 확인
                assertNotNull(apiResponse?.id)
            }
    }
}
