# Reactive Resilience4j

이 프로젝트는 **Spring WebFlux**, **Kotlin Coroutines**, **Spring Data R2DBC** 환경에서**Resilience4j**(CircuitBreaker, Retry, Fallback)를 통합하고 테스트하는 데모 프로젝트

## 개요

어플리케이션은 다음과 같은 과정을 수행하는 논블로킹(Non-blocking) REST API를 제공:
1. 사용자의 요청(Payload)을 수신
2. R2DBC를 통해 인메모리 H2 데이터베이스에 대기 중(Pending) 상태의 요청 로그를 저장
3. `WebClient`를 사용하여 외부 API를 호출
4. 일시적인 장애를 처리하고 연쇄적인 장애를 방지하기 위해 외부 호출을 Resilience4j의 `@Retry` 및 `@CircuitBreaker` 어노테이션으로 래핑(Wrapping)
5. 데이터베이스의 최종 상태를 업데이트 (`SUCCESS`, `FAILED` 또는 `SUCCESS_WITH_FALLBACK`)

## 기술 스택

*   **Kotlin** & **Kotlin Coroutines** (비동기, 논블로킹 실행 환경)
*   **Spring Boot 3.x**
*   **Spring WebFlux** (Reactor & WebClient)
*   **Spring Data R2DBC** (논블로킹 데이터베이스 접근)
*   **H2 Database** (인메모리 DB)
*   **Resilience4j** (CircuitBreaker, Retry, Spring Boot 3 및 Reactor 네이티브 지원)
*   **MockWebServer** (회복성 패턴 검증을 위한 통합 테스트 도구)

## 핵심 기술 사항: Spring AOP와 Reactor 

Resilience4j 어노테이션을 Reactor의 `Mono` 및 Kotlin Coroutines와 통합할 때 Aspect-Oriented Programming (AOP) 평가 순서와 관련하여 몇 가지 문제가 발생할 수 있다

기본적으로 Resilience4j는 `@CircuitBreaker` Aspect를 `@Retry` Aspect **외부**에서 실행함. 이 경우 `WebClient` 호출이 실패하면 `@Retry` Aspect가 내부 예외를 소비하여 재시도를 수행하고, 모든 재시도가 실패한 경우에만 CircuitBreaker로 단일 에러를 전달. 결과적으로 CircuitBreaker는 재시도 메커니즘에 의해 수행된 여러 번의 실패 시도를 정확하게 추적할 수 없다. 또한 `Mono` 체인에서 `@Fallback` 메서드를 사용하면 외부 Aspect 관점에서 예외를 완전히 삼켜버리는(Swallow) 문제가 발생할 수 있다

**이 프로젝트에 적용된 해결 방법:**
1.  **의존성(Dependency) 최적화:** Reactor 타입(`Mono`/`Flux`)을 올바르게 가로채기(Intercept) 위해 `resilience4j-spring-boot3` 및 `resilience4j-reactor` 의존성을 명시적으로 정의. (Spring Cloud CircuitBreaker Starter 사용 시 발생하는 Aspect 충돌 해결)
2.  **명시적인 Aspect 순서 지정:** `application.yaml`에 Aspect 실행 순서를 명시적으로 설정하여 `@Retry`가 `@CircuitBreaker`를 **감싸도록(Wrap)** 만듬. 이를 통해 Circuit Breaker는 Retry 메커니즘이 시도한 각각의 실패를 모두 정확하게 기록할 수 있다.
    ```yaml
    resilience4j.circuitbreaker:
      circuitBreakerAspectOrder: 2
    resilience4j.retry:
      retryAspectOrder: 1
    ```
3.  **프로그래밍 방식의 Fallback 처리:** Reactor 체인 내에서 예외를 삼켜버리는(Swallow) 부작용을 일으킬 수 있는 어노테이션 기반 `fallbackMethod` 속성에 의존하지 않고, 서비스 계층(`ApiOrchestrationService.kt`)에서 예외를 **프로그래밍 방식으로** 직접 처리하여 Fallback을 구현했습니다. 이를 통해 서비스가 단계적 축소(Graceful Degradation)를 수행하기 전에 Resilience Aspect들이 실패를 확실하게 기록하도록 보장합니다.

## 시작하기

### 요구 사항
*   Java 17 이상
*   Gradle

### 어플리케이션 실행

로컬 환경에서 어플리케이션을 실행:
```bash
./gradlew bootRun
```
서버는 기본적으로 `8080` 포트에서 실행

### 테스트 실행

본 프로젝트는 `WebTestClient`와 `MockWebServer`를 활용하여 정상 흐름(Happy Path), 재시도(Retry) 동작, 서킷 브레이커(Circuit Breaker) Open 통제, Fallback 실행 로직을 검증하는 통합 테스트(`ApiControllerIntegrationTest.kt`)를 포함

모든 테스트를 실행하려면 아래 명령어를 입력:
```bash
./gradlew test
```

## API 엔드포인트

**POST** `/api/process`

**Request Body:**
```json
{
  "referenceId": "ORDER-123",
  "data": "Sample payload data"
}
```

**Response:**
```json
{
  "id": 1,
  "referenceId": "ORDER-123",
  "status": "SUCCESS",
  "message": "External result: MOCK_SUCCESS"
}
```
*(외부 API 상태에 따라 `status` 코드는 `SUCCESS_WITH_FALLBACK` 또는 `FAILED`로 반환될 수 있다)*
