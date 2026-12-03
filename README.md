# 가계부

React와 Spring Boot 기반의 개인 자산 및 가계부 통합 관리 웹 서비스입니다.
수입·지출과 현금·통장·카드·투자 계좌를 한곳에서 관리하고, 한 줄로 빠르게 기록하고, 기간별 통계로 돈의 흐름을 봅니다.

- 프론트엔드: React 19 · TypeScript SPA (`frontend/`, Vite)
- 백엔드: Java 21 · Spring Boot 4 REST API (`backend/`, Spring Data JPA)
- 데이터베이스: MySQL 8.4 · 인증: JWT (HttpOnly 쿠키) · 게스트: localStorage UUID 세션

> 처음 만든 버전은 [`legacy`](../../tree/legacy) 브랜치에, Next.js로 다시 만든 버전은 [`v2`](../../tree/v2) 브랜치에 있습니다.
> 이 버전은 새 MySQL 데이터베이스로 시작해요. v2(Postgres)의 기록은 옮겨 오지 않아요.

## 할 수 있는 것

- **한 줄 입력** (`N`): 어디서든 한 줄로 기록해요.
  - `점심 김밥 4500 카드` → 지출 · 식비 · 신용카드
  - `월급 3,200,000` → 수입 · 급여 · 통장
  - `카드값 450000` → 통장 → 신용카드 이체
  - `어제 택시 12만5천 #출장` → 날짜, 한글 금액 단위, 태그까지
- **AI 한 줄 입력** (선택): 규칙으로 못 푸는 줄은 `⌘Enter`로 AI에게 맡겨요. 처음 보는 가게는 키워드로 등록할지 물어봐요. `backend/.env`에 `ANTHROPIC_API_KEY`가 있어야 켜져요. 실행하면 그 한 줄과 계좌·카테고리 이름, 키워드가 Claude API로 보내져요. 실제 API로는 2026년 12월 3일에 확인했어요(`편의점 3000 2500` → 지출 두 건, `정형외과 진료 17500` → 건강, 한 줄에 3~4초). 자동 테스트는 응답 검사 코드만 다루고 실제 API는 부르지 않아요.
- **확인할 것**: AI가 나눈 기록, 처음 보는 곳, 분류 없는 기록은 한 번 확인하도록 모아 둬요.
- **기록**: 목록 · 상세 · 옆 패널의 세 칸 화면. 월 이동, 구분·계좌·카테고리 필터, 메모·태그 검색(`#출장`처럼 적으면 그 태그만), 그 자리에서 고치기, 지우기와 되돌리기.
- **홈**: 이번 달 지출(지난달 같은 기간 대비), 누적 지출, 카테고리별 지출, 지출 달력, 계좌 잔액.
- **통계**: 일 · 주 · 월 · 연 · 직접 지정한 기간의 수입·지출·순수입, 수입·지출 비교 차트, 카테고리별 비중, 잔액(순자산) 추이.
- **계좌(자산관리)**: 현금 · 통장 · 신용카드 · 투자 · 기타. 잔액은 거래로 자동 계산하고, 순자산과 유형별 합계를 보여 줘요.
- **카테고리**: 아이콘·색·키워드 편집. 키워드가 한 줄 입력의 자동 분류 기준이에요.
- **게스트 모드**: 로그인 없이 바로 써 보고, 나중에 회원가입하거나 로그인하면 게스트로 적은 기록을 계정으로 옮겨요.
- **보안**: 세션은 HttpOnly 쿠키의 JWT예요. 로그아웃하면 모든 기기의 세션이 끝나고, 로그인·회원가입·게스트·AI 요청은 주소별로 횟수를 제한해요.
- 명령 팔레트(`⌘K`), 다크 모드, 한국 시간 기준 날짜.

## 돈 모델

- 모든 거래는 **계좌**에 속하고, 종류는 **수입 / 지출 / 이체**예요.
- 신용카드도 계좌예요. 카드로 쓰면 카드 잔액이 마이너스(갚을 돈)가 되고, **카드값 납부는 통장 → 카드 이체**라서 카드 지출이 두 번 잡히지 않아요.
- 잔액은 저장하지 않고 `시작 잔액 + 거래 합계`로 계산해요. 순자산은 모든 계좌 잔액의 합이에요.

## 구조

```
frontend/   React + TypeScript SPA (Vite). Axios로 /api를 호출해요.
  src/api/        REST 클라이언트, 응답 타입(types.ts), 조회 훅(TanStack Query)
  src/components/ 화면 컴포넌트
  src/lib/        한 줄 입력 파서, 날짜(KST), 단축키
backend/    Spring Boot REST API (Layered Architecture)
  controller/     REST 엔드포인트 (/api/...)
  service/        업무 규칙: 기록, 확인할 것, 게스트 병합, 통계, AI 입력
  repository/     Spring Data JPA 저장소 + 조회 전용 SQL(LedgerQueryRepository)
  entity/         JPA 엔티티: User, Wallet, Category, Transaction
  security/       JWT 쿠키 인증, CSRF 헤더 검사
  resources/db/migration/  Flyway 마이그레이션 (MySQL 스키마)
docs/api.md  REST API 명세
```

## 실행

필요한 것: Docker, JDK 21 이상, Node 24 이상

```bash
docker compose up -d
```

```bash
cp backend/.env.example backend/.env
```

`backend/.env`의 `JWT_SECRET`에 `openssl rand -base64 32` 값을 넣어요.

```bash
./backend/dev.sh
```

API가 http://localhost:8080 에서 떠요. 처음 실행하면 Flyway가 테이블을 만들어요. `dev.sh`는 `JAVA_HOME`이 없으면 Homebrew의 JDK를 찾아 써요.

```bash
./backend/dev.sh seed
```

(선택) 데모 계정에 5개월치 데모 데이터를 넣어요. 계정 정보는 `backend/src/main/java/com/moneytracker/seed/DemoSeeder.java`에 있어요.

```bash
npm --prefix frontend install
```

```bash
npm --prefix frontend run dev
```

http://localhost:3000 을 열어요. Vite가 `/api`를 백엔드로 넘겨 줘요.

### 테스트와 검사

```bash
./backend/dev.sh test
```

JUnit 단위 테스트와, Testcontainers로 MySQL을 띄우는 API 통합 테스트를 돌려요. Docker가 켜져 있어야 해요.

```bash
cd frontend && npm run typecheck && npm run lint && npm test && npm run build
```

### 한 덩어리로 빌드하기

```bash
npm --prefix frontend run build
```

```bash
./backend/dev.sh bootJar -PwithFrontend
```

```bash
./backend/dev.sh jar
```

jar 하나가 화면과 API를 함께 서빙해요(http://localhost:8080). `dev.sh`가 찾은 JDK로 `backend/`에서 띄우니 `backend/.env`를 그대로 읽어요. 저장소 루트에서 `java -jar backend/build/libs/money-tracker-0.1.0.jar`로 직접 띄워도 `backend/.env`를 읽고, 다른 곳에서 띄울 때는 `JWT_SECRET` 같은 값을 환경 변수로 넘겨요.

같은 서버의 HTTPS 리버스 프록시(nginx, Caddy 등) 뒤에서 띄울 때는 다음 세 가지를 해요.
- `backend/.env`에 `COOKIE_SECURE=true`, `FORWARD_HEADERS=native`를 넣어요. `FORWARD_HEADERS`가 없으면 모든 요청이 프록시 주소로 보여서 요청 횟수 제한이 모두에게 한꺼번에 걸려요.
- 프록시가 `X-Forwarded-For`를 보내게 해요. Caddy는 기본으로 보내고, nginx는 `proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;`가 필요해요.
- `backend/.env`에 `server.address=127.0.0.1`을 넣어 프록시를 거치지 않는 접속을 막아요.

프록시가 다른 서버나 컨테이너에 있으면 `server.address`는 넣지 말고, 방화벽으로 그 프록시만 들어오게 해요. 프록시 주소는 CIDR로 `TRUSTED_PROXIES`에 적어요(`TRUSTED_PROXIES=10.0.0.5/32`, 여러 개는 쉼표로 구분). `/`가 빠진 값이 있으면 서버가 시작하지 않고 알려 줘요.

서버(jar)를 컨테이너에서 띄울 때도 `server.address`는 넣지 않아요. 컨테이너 안의 127.0.0.1은 호스트가 아니라서 호스트의 프록시가 닿지 못해요. 호스트의 프록시는 컨테이너에 그 Docker 네트워크의 게이트웨이 주소로 들어와요. 그러니 `docker network inspect <네트워크 이름>`에 나오는 Gateway를 `TRUSTED_PROXIES=172.20.0.1/32`처럼 적어요. 네트워크를 다시 만들면 주소가 바뀔 수 있으니 compose 파일에서 서브넷을 고정해 둬요.

어느 경우든 프록시가 요청 본문을 끝까지 받은 뒤에 서버로 넘기게 해요. 서버는 요청을 한 번에 200개까지 처리해서, 본문을 아주 느리게 보내는 접속 200개면 다른 요청이 모두 멈춰요. nginx는 기본으로 그렇게 해요. Caddy는 사이트 블록에 `request_body { max_size 256KB }`를, `reverse_proxy` 블록에 `request_buffers unlimited`를 넣어요(API가 받는 가장 큰 본문은 200KB가 안 돼요). 같은 이유로 jar를 프록시 없이 인터넷에 바로 열지 않아요.

`./backend/dev.sh jar`는 메모리가 바닥나면 서버가 꺼지게 띄워요(`-XX:+ExitOnOutOfMemoryError`). 직접 띄울 때도 `java -XX:+ExitOnOutOfMemoryError -jar backend/build/libs/money-tracker-0.1.0.jar`처럼 `-jar` 앞에 이 옵션을 붙여요. 운영할 때는 systemd(`Restart=always`)나 Docker(`restart: unless-stopped`)처럼 꺼지면 다시 띄워 주는 방식으로 실행해요.

AI 정리는 서버 전체에서 하루 500번까지예요. `AI_DAILY_LIMIT`으로 바꿀 수 있고, 0이면 AI 정리를 막아요. 한 네트워크에서 여러 사람이 동시에 가입하는 사용자 평가 같은 자리에서는 `RATE_LIMIT=false`로 주소별·사용자별 요청 횟수 제한을 꺼요. 이때도 AI 하루 한도는 그대로예요.

## 단축키

| 키 | 동작 |
|---|---|
| `N` | 한 줄 입력 |
| `⌘K` | 명령 팔레트 |
| `/` | 검색 |
| `G` → `D` / `T` / `W` / `C` / `S` | 홈 / 기록 / 계좌 / 카테고리 / 통계 |
| `J` `K` · `E` · `C` · `Enter` · `⌫` | 기록 선택 · 확인 · 분류 바꾸기 · 메모 고치기 · 지우기 |
| `[` `]` | 이전 / 다음 달 (통계에서는 기간) |
| `?` | 단축키 도움말 |

한 줄 입력 안에서: `Enter` 저장, `⇧Enter` 저장하고 계속, `⌘Enter` AI로 정리, `Tab` 자세히 쓰기.
한글 자판 상태에서도 동작해요.
