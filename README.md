# cache-consistency-lab

서버가 여러 대일 때 로컬 캐시가 어긋나는 문제를 재현하고, 단계별로 개선하는 학습용 실험입니다.

**확인하려는 것: 데이터가 얼마나 커지면 TTL보다 버전 확인 방식이 유리한가?**

## 결과

측정은 v3까지 구현한 뒤 같은 조건에서 한 번에 진행합니다.

| 행 수 | TTL 전체 갱신 (v2) | 버전 확인 (v3) |
|---:|---:|---:|
| 1천 | - | - |
| 10만 | - | - |
| 100만 | - | - |

## 단계

앞 버전에 남은 문제를 다음 버전에서 해결합니다.

| 버전 | 방법 | 남은 문제 | 상태 |
|---|---|---|---|
| v0 | 매번 DB 조회 | 조회마다 쿼리 발생 | [완료](src/test/java/cachelab/v0/PriceCacheRepositoryV0Test.java) |
| v1 | 로컬 캐시, 저장한 서버만 갱신 | 다른 서버는 옛 가격 | [완료](src/test/java/cachelab/v1/PriceCacheRepositoryV1Test.java) |
| v2 | 30초마다 전체 갱신 (TTL) | 변경이 없어도 매번 전체 조회 | [완료](src/test/java/cachelab/v2/PriceCacheRepositoryV2Test.java) |
| v3 | 30초마다 버전 확인, 다를 때만 전체 갱신 | 버전을 올리지 않고 DB를 직접 수정하면 계속 옛 가격 | [완료](src/test/java/cachelab/v3/PriceCacheRepositoryV3Test.java) |
| v4 | v3의 함정 보완 | 확인 주기만큼의 지연 | 예정 |

각 단계의 문제와 개선은 로그가 아니라 테스트의 `assert`로 증명합니다.

## 실행

Java 21과 Docker가 필요합니다. MariaDB는 테스트할 때 자동으로 실행됩니다.

```bash
./gradlew test
```

Spring Boot 4 · JdbcTemplate · MariaDB · Testcontainers · JUnit 5
