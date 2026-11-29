package com.moneytracker.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.moneytracker.common.Dates;
import jakarta.servlet.http.Cookie;
import java.math.BigInteger;
import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end API flows against a real MySQL (Testcontainers), through the security filters. The
 * rate limits are pinned on: the tests read backend/.env too, which may turn them off for dev.
 */
@SpringBootTest(properties = {
    "app.rate-limit.enabled=true",
    // 10 seconds in application.yml: shorter here for waitingTooLongIsAConflictAndChangesNothing.
    "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 3",
})
@AutoConfigureMockMvc
@Testcontainers
class ApiFlowTest {

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.4");

    @Autowired
    MockMvc mvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    static final LocalDate TODAY = LocalDate.now(Dates.KST);

    static final AtomicInteger ADDRESSES = new AtomicInteger();

    static String nextAddress() {
        int n = ADDRESSES.incrementAndGet();
        return "10.0." + n / 250 + "." + (n % 250 + 1);
    }

    /**
     * One browser: keeps the session cookie between requests. Each has its own address, so the
     * per-address rate limits stay on here without one test using up another's.
     */
    class Client {
        String token;
        final String address = nextAddress();

        Response send(MockHttpServletRequestBuilder request, Object body) throws Exception {
            request.with(r -> {
                r.setRemoteAddr(address);
                return r;
            });
            request.header("X-Requested-With", "XMLHttpRequest");
            if (token != null) request.cookie(new Cookie("mt_session", token));
            if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
            MockHttpServletResponse res = mvc.perform(request).andReturn().getResponse();
            for (String header : res.getHeaders(HttpHeaders.SET_COOKIE)) {
                if (header.startsWith("mt_session=")) {
                    String value = header.substring("mt_session=".length(), header.indexOf(';'));
                    token = value.isEmpty() ? null : value;
                }
            }
            return new Response(res.getStatus(), res.getContentAsString());
        }

        Response get(String url) throws Exception {
            return send(MockMvcRequestBuilders.get(url), null);
        }

        Response post(String url, Object body) throws Exception {
            return send(MockMvcRequestBuilders.post(url), body);
        }
    }

    record Response(int status, String body) {}

    /** Reads answers without the app's caps on request bodies: a list of records can be bigger. */
    static final JsonMapper ANSWERS = JsonMapper.builder().build();

    @SuppressWarnings("unchecked")
    Map<String, Object> map(Response r) {
        return ANSWERS.readValue(r.body(), Map.class);
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> list(Response r) {
        return ANSWERS.readValue(r.body(), List.class);
    }

    Map<String, Object> body(Object... pairs) {
        Map<String, Object> out = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
        return out;
    }

    String walletId(Client c, String kind) throws Exception {
        return list(c.get("/api/wallets")).stream().filter(w -> w.get("kind").equals(kind) && !w.get("name").toString().contains("("))
            .map(w -> (String) w.get("id")).findFirst().orElseThrow();
    }

    String categoryId(Client c, String name) throws Exception {
        return list(c.get("/api/categories")).stream().filter(x -> x.get("name").equals(name))
            .map(x -> (String) x.get("id")).findFirst().orElseThrow();
    }

    String create(Client c, Object... pairs) throws Exception {
        Response r = c.post("/api/transactions", body(pairs));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        return (String) map(r).get("id");
    }

    /** Sends the calls at the same moment, each on its own thread, and returns their answers in order. */
    List<Response> together(List<Callable<Response>> calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.size());
        try (ExecutorService threads = Executors.newFixedThreadPool(calls.size())) {
            List<Future<Response>> answers = new ArrayList<>();
            for (Callable<Response> call : calls) {
                answers.add(threads.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            List<Response> out = new ArrayList<>();
            for (Future<Response> answer : answers) out.add(answer.get());
            return out;
        }
    }

    /** The same browser on another thread: its own client, the same session. */
    Client copyOf(Client c) {
        Client copy = new Client();
        copy.token = c.token;
        return copy;
    }

    String userId(Client c) throws Exception {
        return (String) map(c.get("/api/auth/me")).get("id");
    }

    /** A MySQL session of the test's own. Root, to read performance_schema. */
    static Connection root() throws Exception {
        return DriverManager.getConnection(
            mysql.getJdbcUrl() + "?useSSL=false&allowPublicKeyRetrieval=true", "root", mysql.getPassword());
    }

    /** Whether a request waits for a users row exclusively (a foreign key check would wait for a shared lock). */
    static boolean waitsForUsersRow(Connection watch) throws Exception {
        try (PreparedStatement locks = watch.prepareStatement("""
            SELECT COUNT(*) FROM performance_schema.data_locks
            WHERE object_schema = DATABASE() AND object_name = 'users' AND index_name = 'PRIMARY'
              AND lock_status = 'WAITING' AND lock_mode LIKE 'X%'
            """); ResultSet count = locks.executeQuery()) {
            return count.next() && count.getInt(1) > 0;
        }
    }

    /**
     * Sends a write while another session holds the user's row, as an earlier write would: it has to wait
     * for that row. The changes (each takes the user's id) run in the other session before it lets go.
     */
    Response behindTheUsersRow(String userId, List<String> changes, Callable<Response> write) throws Exception {
        try (Connection holder = root(); Connection watch = root();
             ExecutorService thread = Executors.newSingleThreadExecutor()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement("SELECT id FROM users WHERE id = ? FOR UPDATE")) {
                lock.setString(1, userId);
                assertThat(lock.executeQuery().next()).isTrue();
            }
            Future<Response> answer = thread.submit(write);
            long deadline = System.nanoTime() + 8_000_000_000L;
            boolean waited = false;
            while (!waited && !answer.isDone() && System.nanoTime() < deadline) {
                waited = waitsForUsersRow(watch);
                if (!waited) Thread.sleep(5);
            }
            for (String change : waited ? changes : List.<String>of()) {
                try (PreparedStatement update = holder.prepareStatement(change)) {
                    update.setString(1, userId);
                    assertThat(update.executeUpdate()).isEqualTo(1);
                }
            }
            holder.commit();
            Response r = answer.get();
            assertThat(waited).as("waited for the users row: " + r).isTrue();
            return r;
        }
    }

    Client signedUp(String email) throws Exception {
        Client c = new Client();
        Response r = c.post("/api/auth/signup", body("email", email, "password", "test-pass-1234", "name", "테스트"));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        return c;
    }

    @Test
    void guestBecomesTheAccountOnSignupAndMergesOnLogin() throws Exception {
        // A guest writes a record, then signs up: the same data is now the account's.
        String firstGuest = UUID.randomUUID().toString();
        Client browser = new Client();
        assertThat(map(browser.post("/api/auth/guest", body("guestId", firstGuest))).get("user"))
            .extracting("guest").isEqualTo(true);
        create(browser, "type", "expense", "amount", 1200, "date", TODAY.toString(),
            "walletId", walletId(browser, "cash"), "memo", "붕어빵");
        // Someone who copied the guest's UUID gets a guest session of their own...
        Client copied = new Client();
        assertThat(copied.post("/api/auth/guest", body("guestId", firstGuest)).status()).isEqualTo(200);
        Map<String, Object> signup = map(browser.post("/api/auth/signup", body(
            "email", "Alice@Example.test", "password", "alice-pass-1234", "name", " 앨리스 ", "guestId", firstGuest)));
        assertThat(signup.get("merged")).isEqualTo(1);
        assertThat(signup.get("user")).extracting("guest", "email", "name").containsExactly(false, "alice@example.test", "앨리스");
        assertThat(list(browser.get("/api/transactions?month=" + TODAY.toString().substring(0, 7))))
            .singleElement().extracting("memo", "reviewReason").containsExactly("붕어빵", "uncategorized");
        // ...which stops working once the guest is an account: only the browser that signed up holds it.
        // The 401 leaves the cookie alone: it could reach a browser after another tab's sign-in.
        String oldToken = copied.token;
        assertThat(copied.get("/api/auth/me").status()).isEqualTo(401);
        assertThat(copied.token).isEqualTo(oldToken);

        // A second guest on another device, with a 현금 that started at 1,000 and a wallet of its own.
        String secondGuest = UUID.randomUUID().toString();
        Client phone = new Client();
        phone.post("/api/auth/guest", body("guestId", secondGuest));
        String guestCash = walletId(phone, "cash");
        assertThat(phone.send(put("/api/wallets/" + guestCash), body("name", "현금", "kind", "cash", "openingBalance", 1000))
            .status()).isEqualTo(204);
        String savings = (String) map(phone.post("/api/wallets", body("name", "비상금", "kind", "cash", "openingBalance", 5000)))
            .get("id");
        create(phone, "type", "expense", "amount", 300, "date", TODAY.toString(), "walletId", guestCash,
            "categoryId", categoryId(phone, "카페·간식"), "memo", "게스트 커피", "origin", "quick");
        create(phone, "type", "transfer", "amount", 2000, "date", TODAY.toString(), "walletId", savings,
            "toWalletId", guestCash, "memo", "꺼내 쓰기");
        // To the parser "gs 25" is the GS25 the account's 생활 has: the merge drops it.
        Map<String, Object> living = list(phone.get("/api/categories")).stream().filter(x -> x.get("name").equals("생활"))
            .findFirst().orElseThrow();
        assertThat(phone.send(put("/api/categories/" + living.get("id")), body("kind", "expense", "name", "생활",
            "icon", living.get("icon"), "color", living.get("color"), "keywords", List.of("휴지"))).status()).isEqualTo(204);
        assertThat(phone.post("/api/categories/" + categoryId(phone, "식비") + "/keywords", body("keyword", "gs 25")).status())
            .isEqualTo(204);
        // Its bank and card are the account's own (same kind and name, nothing to count twice).
        create(phone, "type", "expense", "amount", 700, "date", TODAY.toString(), "walletId", walletId(phone, "card"),
            "categoryId", categoryId(phone, "식비"), "memo", "게스트 점심");
        create(phone, "type", "transfer", "amount", 500, "date", TODAY.toString(), "walletId", walletId(phone, "bank"),
            "toWalletId", walletId(phone, "card"), "memo", "게스트 카드값");

        Map<String, Object> login = map(phone.post("/api/auth/login",
            body("email", "alice@example.test", "password", "alice-pass-1234", "guestId", secondGuest)));
        assertThat(login.get("merged")).isEqualTo(4);
        assertThat(list(phone.get("/api/categories")).toString()).contains("GS25").doesNotContain("gs 25");
        Map<Object, List<Object>> moved = new HashMap<>();
        list(phone.get("/api/transactions?month=" + TODAY.toString().substring(0, 7))).forEach(t -> moved.put(t.get("memo"),
            Arrays.asList(t.get("walletName"), t.get("toWalletName"), t.get("categoryName"))));
        assertThat(moved).containsEntry("게스트 커피", Arrays.asList("현금 (게스트)", null, "카페·간식"))
            .containsEntry("꺼내 쓰기", Arrays.asList("비상금", "현금 (게스트)", null))
            .containsEntry("게스트 점심", Arrays.asList("신용카드", null, "식비"))
            .containsEntry("게스트 카드값", Arrays.asList("주거래 통장", "신용카드", null))
            .hasSize(5);

        Map<String, Long> balances = new HashMap<>();
        list(phone.get("/api/wallets")).forEach(w -> balances.put((String) w.get("name"), ((Number) w.get("balance")).longValue()));
        // The account's own 현금 (opening 0) kept its balance; the guest's 현금 came over renamed, balance intact.
        assertThat(balances).containsEntry("현금", -1200L).containsEntry("현금 (게스트)", 1000L - 300 + 2000)
            .containsEntry("비상금", 3000L).containsEntry("신용카드", -200L).containsEntry("주거래 통장", -500L).hasSize(5);

        // The guest row is gone: its UUID now starts a brand-new guest.
        Client stale = new Client();
        Map<String, Object> again = map(stale.post("/api/auth/guest", body("guestId", secondGuest)));
        assertThat(again.get("user")).extracting("guest").isEqualTo(true);
        assertThat(list(stale.get("/api/transactions?month=" + TODAY.toString().substring(0, 7)))).isEmpty();
    }

    @Test
    void serverDecidesWhatNeedsReviewAndUndoPutsRecordsBackExactly() throws Exception {
        Client c = signedUp("bob@example.test");
        String card = walletId(c, "card");
        String cafe = categoryId(c, "카페·간식");
        String date = TODAY.toString();

        String firstVisit = create(c, "type", "expense", "amount", 5300, "date", date, "walletId", card,
            "categoryId", cafe, "memo", "블루보틀 라떼", "tags", List.of("#주말", "주말"), "origin", "quick",
            "sourceText", "  블루보틀 라떼 5300  ");
        String secondVisit = create(c, "type", "expense", "amount", 5300, "date", date, "walletId", card,
            "categoryId", cafe, "memo", "블루보틀 콜드브루", "origin", "quick");
        String aiDraft = create(c, "type", "expense", "amount", 4800, "date", date, "walletId", card,
            "categoryId", cafe, "memo", "공차", "origin", "ai");
        String noCategory = create(c, "type", "expense", "amount", 17500, "date", date, "walletId", card, "memo", "병원");

        Map<String, Map<String, Object>> rows = new HashMap<>();
        list(c.get("/api/transactions?month=" + date.substring(0, 7))).forEach(r -> rows.put((String) r.get("id"), r));
        assertThat(rows.get(firstVisit)).extracting("reviewReason", "pending", "tags", "sourceText")
            .containsExactly("new_place", true, List.of("주말"), "블루보틀 라떼 5300");
        assertThat(rows.get(secondVisit).get("reviewReason")).isNull();
        assertThat(rows.get(aiDraft).get("reviewReason")).isEqualTo("ai");
        assertThat(rows.get(noCategory).get("reviewReason")).isEqualTo("uncategorized");
        assertThat(map(c.get("/api/review-count")).get("count")).isEqualTo(3);

        // Picking a category in the inline editor confirms the record.
        assertThat(c.send(patch("/api/transactions/" + noCategory), body("patch", body("categoryId", categoryId(c, "건강"))))
            .status()).isEqualTo(204);
        assertThat(map(c.get("/api/review-count")).get("count")).isEqualTo(2);

        // Delete → restore brings back the same id, creation time and review state; twice is refused.
        Response deleted = c.send(delete("/api/transactions/" + firstVisit), null);
        Map<String, Object> snapshot = map(deleted);
        assertThat(c.post("/api/transactions/restore", snapshot).status()).isEqualTo(200);
        assertThat(c.post("/api/transactions/restore", snapshot).status()).isEqualTo(409);
        Map<String, Object> back = list(c.get("/api/transactions?month=" + date.substring(0, 7))).stream()
            .filter(r -> r.get("id").equals(firstVisit)).findFirst().orElseThrow();
        assertThat(back).extracting("createdAt", "reviewReason", "sourceText")
            .containsExactly(snapshot.get("createdAt"), "new_place", "블루보틀 라떼 5300");
    }

    @Test
    @SuppressWarnings("unchecked")
    void netWorthInStatsMatchesTheWalletBalances() throws Exception {
        Client c = signedUp("carol@example.test");
        String bank = walletId(c, "bank");
        String card = walletId(c, "card");
        c.send(put("/api/wallets/" + bank), body("name", "주거래 통장", "kind", "bank", "openingBalance", 100_000));
        String tenDaysAgo = TODAY.minusDays(10).toString();
        create(c, "type", "income", "amount", 50_000, "date", tenDaysAgo, "walletId", bank, "categoryId", categoryId(c, "급여"));
        create(c, "type", "expense", "amount", 20_000, "date", TODAY.minusDays(5).toString(), "walletId", card,
            "categoryId", categoryId(c, "식비"));
        create(c, "type", "transfer", "amount", 5_000, "date", TODAY.minusDays(3).toString(), "walletId", bank,
            "toWalletId", card, "memo", "카드값");

        Map<String, Object> stats = map(c.get("/api/stats?from=" + TODAY.minusDays(30) + "&to=" + TODAY + "&unit=week"));
        assertThat(stats.get("openingNetWorth")).isEqualTo(100_000);
        assertThat(stats.get("summary")).extracting("income", "expense").containsExactly(50_000, 20_000);
        List<Map<String, Object>> buckets = (List<Map<String, Object>>) stats.get("buckets");
        long walletTotal = list(c.get("/api/wallets")).stream().mapToLong(w -> ((Number) w.get("balance")).longValue()).sum();
        assertThat(((Number) buckets.getLast().get("netWorth")).longValue()).isEqualTo(walletTotal).isEqualTo(130_000);
        assertThat(map(c.get("/api/stats?from=2026-11-30&to=2026-11-01")).get("error")).isNotNull();
    }

    @Test
    void apiNeedsASessionTheHeaderAndYourOwnIds() throws Exception {
        Client anonymous = new Client();
        assertThat(anonymous.get("/api/wallets").status()).isEqualTo(401);

        Client dave = signedUp("dave@example.test");
        String daveRecord = create(dave, "type", "expense", "amount", 1000, "date", TODAY.toString(),
            "walletId", walletId(dave, "cash"), "memo", "비밀");

        // Without X-Requested-With a state-changing request is refused even with a valid cookie.
        var noHeader = delete("/api/transactions/" + daveRecord).cookie(new Cookie("mt_session", dave.token));
        assertThat(mvc.perform(noHeader).andReturn().getResponse().getStatus()).isEqualTo(403);

        Client erin = signedUp("erin@example.test");
        assertThat(erin.send(delete("/api/transactions/" + daveRecord), null).status()).isEqualTo(404);
        assertThat(erin.send(patch("/api/transactions/" + daveRecord), body("patch", body("memo", "x"))).status()).isEqualTo(404);
        assertThat(map(erin.post("/api/transactions", body("type", "expense", "amount", 1, "date", TODAY.toString(),
            "walletId", walletId(dave, "cash")))).get("error")).isEqualTo("계좌를 찾을 수 없어요.");

        String erinsToken = erin.token;
        assertThat(erin.post("/api/auth/logout", null).status()).isEqualTo(204);
        assertThat(erin.get("/api/wallets").status()).isEqualTo(401);
        // A copy of the old cookie is refused too: sign-out ends the session on every device.
        Client copy = new Client();
        copy.token = erinsToken;
        assertThat(copy.get("/api/wallets").status()).isEqualTo(401);
        Client again = new Client();
        assertThat(again.post("/api/auth/login", body("email", "erin@example.test", "password", "test-pass-1234")).status())
            .isEqualTo(200);
        assertThat(again.get("/api/wallets").status()).isEqualTo(200);

        // The header check holds for an encoded path too (Spring routes /%61pi/... as /api/...).
        var encoded = MockMvcRequestBuilders.post(URI.create("/%61pi/auth/logout")).cookie(new Cookie("mt_session", again.token));
        assertThat(mvc.perform(encoded).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(again.get("/api/wallets").status()).isEqualTo(200);
    }

    @Test
    void placesAndEmailsCompareExactlyAfterLowercasing() throws Exception {
        Client c = signedUp("frank@example.test");
        String card = walletId(c, "card");
        String cafe = categoryId(c, "카페·간식");
        String date = TODAY.toString();
        Map<String, String> memos = new LinkedHashMap<>();
        for (String memo : List.of("Café 라떼", "cafe 아메리카노", "cu 음료", "ＣＵ 간식", "Starbucks 라떼", "starbucks 콜드브루")) {
            memos.put(create(c, "type", "expense", "amount", 4500, "date", date, "walletId", card, "categoryId", cafe,
                "memo", memo, "origin", "quick"), memo);
        }
        Map<String, Object> reasons = new HashMap<>();
        list(c.get("/api/transactions?month=" + date.substring(0, 7))).forEach(r -> reasons.put(memos.get(r.get("id")),
            r.get("reviewReason")));
        // Accents and full-width forms are different places; only case is folded.
        assertThat(reasons).containsEntry("Café 라떼", "new_place").containsEntry("cafe 아메리카노", "new_place")
            .containsEntry("cu 음료", "new_place").containsEntry("ＣＵ 간식", "new_place")
            .containsEntry("Starbucks 라떼", "new_place").containsEntry("starbucks 콜드브루", null);

        // A first word that grows when lowercased still fits its column.
        assertThat(c.post("/api/transactions", body("type", "expense", "amount", 1000, "date", date, "walletId", card,
            "memo", "İ".repeat(150))).status()).isEqualTo(200);

        // Addresses are ASCII, as in v2 and the browser's type="email".
        assertThat(map(new Client().post("/api/auth/signup", body("email", "josé@example.test", "password", "test-pass-1234")))
            .get("error")).isEqualTo("이메일 형식이 올바르지 않아요.");
        assertThat(new Client().post("/api/auth/signup", body("email", "ｆrank@example.test", "password", "test-pass-1234"))
            .status()).isEqualTo(400);
        assertThat(new Client().post("/api/auth/login", body("email", "ＦＲＡＮＫ@example.test", "password", "test-pass-1234"))
            .status()).isEqualTo(401);
    }

    @Test
    void amountsAreWholeWonOnEveryPath() throws Exception {
        Client c = signedUp("grace@example.test");
        String cash = walletId(c, "cash");
        String date = TODAY.toString();
        assertThat(c.post("/api/transactions", body("type", "expense", "amount", 4500.7, "date", date, "walletId", cash))
            .status()).isEqualTo(400);
        assertThat(c.post("/api/transactions", body("type", "expense", "amount", "4500", "date", date, "walletId", cash))
            .status()).isEqualTo(400);
        assertThat(c.post("/api/transactions", body("type", "expense", "amount", "", "date", date, "walletId", cash))
            .status()).isEqualTo(400);
        assertThat(map(c.post("/api/transactions", body("type", "expense", "date", date, "walletId", cash)))
            .get("error")).isEqualTo("금액을 입력해 주세요.");
        // Dates stay within the years the app takes (9999-12-31 used to end in a 500).
        assertThat(map(c.post("/api/transactions", body("type", "expense", "amount", 1, "date", "9999-01-01", "walletId", cash)))
            .get("error")).isEqualTo("날짜가 올바르지 않아요.");
        assertThat(c.get("/api/transactions?from=9999-12-31&to=9999-12-31").status()).isEqualTo(400);
        assertThat(c.get("/api/stats?from=9999-12-31&to=9999-12-31").status()).isEqualTo(400);
        assertThat(c.get("/api/transactions?month=9999-12").status()).isEqualTo(200);
        assertThat(c.get("/api/dashboard?month=0000-01").status()).isEqualTo(200);
        String id = create(c, "type", "expense", "amount", 4500, "date", date, "walletId", cash);

        BigInteger wraps = BigInteger.TWO.pow(64).add(BigInteger.valueOf(4500));
        assertThat(map(c.send(patch("/api/transactions/" + id), body("patch", body("amount", wraps)))).get("error"))
            .isEqualTo("금액이 너무 커요.");
        assertThat(c.send(patch("/api/transactions/" + id), body("patch", body("amount", 1.5))).status()).isEqualTo(400);
        assertThat(c.send(patch("/api/transactions/" + id), body("patch", body("amount", "4500"))).status()).isEqualTo(400);
        assertThat(list(c.get("/api/transactions?month=" + date.substring(0, 7)))).singleElement()
            .extracting("amount").isEqualTo(4500);

        assertThat(c.post("/api/wallets", body("name", "비상금", "kind", "cash", "openingBalance", 1000.9)).status())
            .isEqualTo(400);
        assertThat(map(c.post("/api/wallets", body("name", "비상금", "kind", "cash", "openingBalance", Long.MIN_VALUE)))
            .get("error")).isEqualTo("잔액이 너무 커요.");
        // A full edit names the opening balance, so a missing one never resets it to 0.
        assertThat(map(c.send(put("/api/wallets/" + cash), body("name", "현금", "kind", "cash"))).get("error"))
            .isEqualTo("시작 잔액을 입력해 주세요.");

        // Restore takes back the server's own snapshot: timestamps outside the app's years are refused.
        Map<String, Object> snapshot = map(c.send(delete("/api/transactions/" + id), null));
        Map<String, Object> forged = new HashMap<>(snapshot);
        forged.put("createdAt", "+10000-01-01T00:00:00Z");
        assertThat(map(c.post("/api/transactions/restore", forged)).get("error")).isEqualTo("되돌릴 기록이 올바르지 않아요.");
        assertThat(c.post("/api/transactions/restore", snapshot).status()).isEqualTo(200);
        // A 7th fractional digit is cut, as DATETIME(6) keeps it, so MySQL can't round it into the year 3000.
        Map<String, Object> late = new HashMap<>(map(c.send(delete("/api/transactions/" + id), null)));
        late.put("createdAt", "2999-12-31T23:59:59.9999999Z");
        assertThat(c.post("/api/transactions/restore", late).status()).isEqualTo(200);
        Map<String, Object> kept = map(c.send(delete("/api/transactions/" + id), null));
        assertThat(kept.get("createdAt")).isEqualTo("2999-12-31T23:59:59.999999Z");
        assertThat(c.post("/api/transactions/restore", kept).status()).isEqualTo(200);

        // A from/to pair that doesn't make a range is a 400, as on /api/stats, instead of a silent month.
        assertThat(c.get("/api/transactions?from=" + date + "&to=" + TODAY.minusDays(3)).status()).isEqualTo(400);
        assertThat(c.get("/api/transactions?from=" + date).status()).isEqualTo(400);
        assertThat(list(c.get("/api/transactions?from=" + TODAY.minusDays(3) + "&to=" + date))).hasSize(1);
    }

    @Test
    void signInIsThrottledPerAddress() throws Exception {
        signedUp("heidi@example.test");
        Client guesser = new Client();
        // Requests the header check refuses (a cross-site page, say) never count.
        for (int i = 0; i < 6; i++) {
            var crossSite = MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body("email", "heidi@example.test", "password", "x")))
                .with(r -> {
                    r.setRemoteAddr(guesser.address);
                    return r;
                });
            assertThat(mvc.perform(crossSite).andReturn().getResponse().getStatus()).isEqualTo(403);
        }
        for (int i = 0; i < 5; i++) {
            assertThat(guesser.post("/api/auth/login", body("email", "heidi@example.test", "password", "wrong-" + i)).status())
                .isEqualTo(401);
        }
        var blocked = MockMvcRequestBuilders.post("/api/auth/login").header("X-Requested-With", "XMLHttpRequest")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body("email", "heidi@example.test", "password", "test-pass-1234")))
            .with(r -> {
                r.setRemoteAddr(guesser.address);
                return r;
            });
        MockHttpServletResponse res = mvc.perform(blocked).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader("Retry-After")).isNotNull();
        assertThat(res.getContentAsString()).contains("요청이 너무 많아요.");
        // Someone else signs in as usual.
        assertThat(new Client().post("/api/auth/login", body("email", "heidi@example.test", "password", "test-pass-1234"))
            .status()).isEqualTo(200);
    }

    @Test
    void bundledPagesFallBackToTheApp() throws Exception {
        // src/test/resources/static/index.html stands in for the built frontend.
        for (String page : List.of("/", "/login", "/transactions", "/transactions/", "/stats", "/old/bookmark")) {
            MockHttpServletResponse res = mvc.perform(MockMvcRequestBuilders.get(page)).andReturn().getResponse();
            assertThat(res.getStatus()).as(page).isEqualTo(200);
            // MockMvc doesn't follow the welcome page's forward for "/"; a server serves index.html there.
            assertThat(res.getContentAsString().contains("test-spa-shell") || "index.html".equals(res.getForwardedUrl()))
                .as(page).isTrue();
        }
        Client anonymous = new Client();
        assertThat(anonymous.get("/assets/missing.js").status()).isEqualTo(404);
        assertThat(anonymous.get("/api").status()).isEqualTo(401);
        Client ivan = signedUp("ivan@example.test");
        assertThat(map(ivan.get("/api/nothing-here")).get("error")).isEqualTo("찾을 수 없어요.");
        assertThat(ivan.get("/api").status()).isEqualTo(404);
    }

    @Test
    void requestBodiesStaySmallAndPlain() throws Exception {
        // Over the document limit (65,536 characters): refused while reading, before anything else runs.
        String huge = "x".repeat(70_000) + "@example.test";
        assertThat(map(new Client().post("/api/auth/login", body("email", huge, "password", "x"))).get("error"))
            .isEqualTo("입력값을 확인해 주세요.");
        // Forms and multipart aren't read at all (the API takes JSON only).
        Client c = signedUp("judy@example.test");
        var form = MockMvcRequestBuilders.put("/api/wallets/" + walletId(c, "cash"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("name=x&kind=cash")
            .header("X-Requested-With", "XMLHttpRequest").cookie(new Cookie("mt_session", c.token));
        assertThat(mvc.perform(form).andReturn().getResponse().getStatus()).isEqualTo(400);
        var bigForm = MockMvcRequestBuilders.post("/api/auth/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .content("email=" + "x".repeat(5_000)).header("X-Requested-With", "XMLHttpRequest");
        assertThat(mvc.perform(bigForm).andReturn().getResponse().getStatus()).isEqualTo(400);

        // One string is at most 10,000 characters: past that Jackson refuses it before the service sees it.
        String cash = walletId(c, "cash");
        assertThat(map(c.post("/api/transactions", body("type", "expense", "amount", 1000, "date", TODAY.toString(),
            "walletId", cash, "memo", "메".repeat(10_000)))).get("error")).isEqualTo("메모는 200자까지 쓸 수 있어요.");
        assertThat(map(c.post("/api/transactions", body("type", "expense", "amount", 1000, "date", TODAY.toString(),
            "walletId", cash, "memo", "메".repeat(10_001)))).get("error")).isEqualTo("입력값을 확인해 주세요.");
        // The biggest real body still fits: a category with 50 keywords of 30 characters.
        List<String> keywords = new ArrayList<>();
        for (int i = 0; i < 50; i++) keywords.add("키".repeat(29) + (char) ('가' + i));
        assertThat(c.post("/api/categories", body("kind", "expense", "name", "가".repeat(30), "icon", "🍜",
            "color", "#64748b", "keywords", keywords)).status()).isEqualTo(200);

        // A body can't make Jackson build a huge tree: tokens (1,000) and nesting are capped.
        String id = create(c, "type", "expense", "amount", 1000, "date", TODAY.toString(), "walletId", cash);
        String manyTokens = "{\"patch\":{\"x\":[" + "{},".repeat(500) + "{}]}}";
        var tokens = patch("/api/transactions/" + id).contentType(MediaType.APPLICATION_JSON).content(manyTokens)
            .header("X-Requested-With", "XMLHttpRequest").cookie(new Cookie("mt_session", c.token));
        assertThat(mvc.perform(tokens).andReturn().getResponse().getStatus()).isEqualTo(400);
        String deep = "{\"patch\":{\"x\":" + "[".repeat(100) + "]".repeat(100) + "}}";
        var nested = patch("/api/transactions/" + id).contentType(MediaType.APPLICATION_JSON).content(deep)
            .header("X-Requested-With", "XMLHttpRequest").cookie(new Cookie("mt_session", c.token));
        assertThat(mvc.perform(nested).andReturn().getResponse().getStatus()).isEqualTo(400);

        // Property names aren't pooled in a shared table that one hostile body could spoil.
        assertThat(json.tokenStreamFactory().isEnabled(TokenStreamFactory.Feature.CANONICALIZE_PROPERTY_NAMES)).isFalse();
    }

    @Test
    void defaultWalletIsTheOneUsedMostUpToToday() throws Exception {
        Client c = signedUp("quinn@example.test");
        String cash = walletId(c, "cash");
        String card = walletId(c, "card");
        create(c, "type", "expense", "amount", 1000, "date", TODAY.toString(), "walletId", cash);
        for (LocalDate uncounted : List.of(TODAY.plusDays(1), TODAY.plusDays(2), TODAY.minusDays(61), TODAY.minusDays(62))) {
            create(c, "type", "expense", "amount", 1000, "date", uncounted.toString(), "walletId", card);
        }
        assertThat(map(c.get("/api/entry-context")).get("defaultWalletId")).isEqualTo(cash);
        for (int daysAgo : List.of(0, 60)) {
            create(c, "type", "expense", "amount", 1000, "date", TODAY.minusDays(daysAgo).toString(), "walletId", card);
        }
        assertThat(map(c.get("/api/entry-context")).get("defaultWalletId")).isEqualTo(card);
    }

    @Test
    void overlappingWritesOfOneUserAllLand() throws Exception {
        Client c = signedUp("karl@example.test");
        String month = TODAY.toString().substring(0, 7);
        String id = create(c, "type", "expense", "amount", 1000, "date", TODAY.toString(), "walletId", walletId(c, "cash"),
            "memo", "시작", "tags", List.of("x1", "x2", "x3"));
        Client c1 = copyOf(c);
        Client c2 = copyOf(c);
        for (int i = 1; i <= 15; i++) {
            int amount = 1000 + i;
            String memo = "메모 " + i;
            // Two edits of one record: both land, whichever came first.
            assertThat(together(List.of(
                () -> c1.send(patch("/api/transactions/" + id), body("patch", body("amount", amount))),
                () -> c2.send(patch("/api/transactions/" + id), body("patch", body("memo", memo)))))
            ).extracting(Response::status).containsExactly(204, 204);
            assertThat(list(c.get("/api/transactions?month=" + month))).singleElement()
                .extracting("amount", "memo").containsExactly(amount, memo);
            // Two tag lists: one of them wins whole, and the record can still be edited.
            together(List.of(
                () -> c1.send(patch("/api/transactions/" + id), body("patch", body("tags", List.of()))),
                () -> c2.send(patch("/api/transactions/" + id), body("patch", body("tags", List.of("a1", "a2", "a3", "a4"))))));
            assertThat((List<?>) list(c.get("/api/transactions?month=" + month)).getFirst().get("tags")).size().isIn(0, 4);
            assertThat(c.send(patch("/api/transactions/" + id), body("patch", body("tags", List.of("x1", "x2", "x3")))).status())
                .isEqualTo(204);

            // A confirm and an edit: both land. The record is uncategorized, so it came in pending.
            String pending = create(c, "type", "expense", "amount", 500, "date", "2026-01-05",
                "walletId", walletId(c, "cash"), "origin", "quick", "sourceText", "줄");
            together(List.of(
                () -> c1.post("/api/transactions/" + pending + "/confirm", null),
                () -> c2.send(patch("/api/transactions/" + pending), body("patch", body("amount", 7777)))));
            assertThat(list(c.get("/api/transactions?month=2026-01"))).singleElement()
                .satisfies(t -> assertThat(t).extracting("amount").isEqualTo(7777))
                .satisfies(t -> assertThat(t.get("reviewedAt")).isNotNull());

            // Two deletes of one record: the second finds it gone.
            assertThat(together(List.of(
                () -> c1.send(delete("/api/transactions/" + pending), null),
                () -> c2.send(delete("/api/transactions/" + pending), null)))
            ).extracting(Response::status).containsExactlyInAnyOrder(200, 404);

            // Keywords: a shorter list and a new word at once, then one word for two categories at once.
            String category = (String) map(c.post("/api/categories", body("kind", "expense", "name", "묶음 " + i, "icon", "📦",
                "color", "#64748b", "keywords", List.of("k1-" + i, "k2-" + i, "k3-" + i)))).get("id");
            String word = "new-" + i;
            String put = "k1-" + i;
            together(List.of(
                () -> c1.send(put("/api/categories/" + category), body("kind", "expense", "name", "묶음", "icon", "📦",
                    "color", "#64748b", "keywords", List.of(put))),
                () -> c2.post("/api/categories/" + category + "/keywords", body("keyword", word))));
            assertThat(c.post("/api/categories/" + categoryId(c, "식비") + "/keywords", body("keyword", "other-" + i)).status())
                .isEqualTo(204);
            String contested = "contested-" + i;
            assertThat(together(List.of(
                () -> c1.post("/api/categories/" + categoryId(c1, "교통") + "/keywords", body("keyword", contested)),
                () -> c2.post("/api/categories/" + categoryId(c2, "생활") + "/keywords", body("keyword", contested))))
            ).extracting(Response::status).containsExactlyInAnyOrder(204, 400);
            assertThat(c.send(delete("/api/categories/" + category), null).status()).isEqualTo(204);
        }
    }

    @Test
    void savesDuringAGuestLoginComeAlongOrAreRefused() throws Exception {
        for (int round = 0; round < 6; round++) {
            String email = "leo" + round + "@example.test";
            signedUp(email);
            String guestId = UUID.randomUUID().toString();
            Client guest = new Client();
            guest.post("/api/auth/guest", body("guestId", guestId));
            String cash = walletId(guest, "cash");
            List<String> saved = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                saved.add(create(guest, "type", "expense", "amount", 100 + i, "date", TODAY.toString(), "walletId", cash));
            }

            // Another tab keeps saving as the guest while the login merges it.
            AtomicBoolean merged = new AtomicBoolean();
            List<Integer> refused = new ArrayList<>();
            // As the login page does it (the guest's cookie and its UUID), then by the UUID alone.
            Client account = round % 2 == 0 ? copyOf(guest) : new Client();
            Client tab = copyOf(guest);
            String guestToken = guest.token;
            List<Response> answers = together(List.of(
                () -> {
                    for (int i = 0; i < 500 && !merged.get(); i++) {
                        tab.token = guestToken;
                        Response r = tab.post("/api/transactions",
                            body("type", "expense", "amount", 5000 + i, "date", TODAY.toString(), "walletId", cash));
                        if (r.status() == 200) saved.add((String) map(r).get("id"));
                        else refused.add(r.status());
                    }
                    return null;
                },
                () -> {
                    Response r = account.post("/api/auth/login", body("email", email, "password", "test-pass-1234", "guestId", guestId));
                    merged.set(true);
                    return r;
                }));
            assertThat(answers.get(1).status()).as(answers.get(1).body()).isEqualTo(200);
            assertThat(refused).allMatch(status -> status == 401 || status == 409);
            List<Map<String, Object>> records = list(account.get("/api/transactions?month=" + TODAY.toString().substring(0, 7)));
            assertThat(records).extracting(t -> t.get("id")).containsExactlyInAnyOrderElementsOf(new ArrayList<Object>(saved));
            assertThat(map(answers.get(1)).get("merged")).isEqualTo(records.size());
        }
    }

    @Test
    void oneGuestGoesToOnePlaceOnly() throws Exception {
        for (int round = 0; round < 6; round++) {
            String email = "mia" + round + "@example.test";
            signedUp(email);
            String first = "mia-first" + round + "@example.test";
            String second = "mia-second" + round + "@example.test";
            String guestId = UUID.randomUUID().toString();
            Client guest = new Client();
            guest.post("/api/auth/guest", body("guestId", guestId));
            for (int i = 0; i < 5; i++) {
                create(guest, "type", "expense", "amount", 100 + i, "date", TODAY.toString(), "walletId", walletId(guest, "cash"));
            }

            // Two sign-ups and two logins from the same guest, all at once, half of them with its cookie too.
            List<Response> answers = together(List.of(
                () -> copyOf(guest).post("/api/auth/signup", body("email", first, "password", "test-pass-1234", "guestId", guestId)),
                () -> new Client().post("/api/auth/login", body("email", email, "password", "test-pass-1234", "guestId", guestId)),
                () -> new Client().post("/api/auth/signup", body("email", second, "password", "test-pass-1234", "guestId", guestId)),
                () -> copyOf(guest).post("/api/auth/login", body("email", email, "password", "test-pass-1234", "guestId", guestId))));
            assertThat(answers).allSatisfy(r -> assertThat(r.status()).as(r.body()).isEqualTo(200));
            assertThat(answers.stream().mapToInt(r -> (Integer) map(r).get("merged")).sum()).isEqualTo(5);
            // Every account still opens, and the five records are in exactly one of them.
            int found = 0;
            for (String each : List.of(email, first, second)) {
                Client c = new Client();
                assertThat(c.post("/api/auth/login", body("email", each, "password", "test-pass-1234")).status()).as(each).isEqualTo(200);
                int n = list(c.get("/api/transactions?month=" + TODAY.toString().substring(0, 7))).size();
                assertThat(n).isIn(0, 5);
                found += n;
            }
            assertThat(found).isEqualTo(5);
        }
    }

    @Test
    void everyWriteWaitsForTheUsersRow() throws Exception {
        Client c = signedUp("olga@example.test");
        String user = userId(c);
        String cash = walletId(c, "cash");
        Map<String, Object> record = body("type", "expense", "amount", 4500, "date", TODAY.toString(), "walletId", cash);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(create(c, "type", "expense", "amount", 1000 + i, "date", TODAY.toString(), "walletId", cash, "origin", "quick"));
        }
        assertThat(c.post("/api/transactions/" + ids.get(4) + "/confirm", null).status()).isEqualTo(204);
        Map<String, Object> snapshot = map(c.send(delete("/api/transactions/" + ids.get(5)), null));
        Map<String, Object> wallet = body("name", "비상금", "kind", "cash", "openingBalance", 5);
        String spare = (String) map(c.post("/api/wallets", wallet)).get("id");
        Map<String, Object> category = body("kind", "expense", "name", "새 분류", "icon", "📦", "color", "#64748b");
        String extra = (String) map(c.post("/api/categories", category)).get("id");

        Map<String, Callable<Response>> writes = new LinkedHashMap<>();
        writes.put("create a record", () -> c.post("/api/transactions", record));
        writes.put("edit a record", () -> c.send(put("/api/transactions/" + ids.get(0)), record));
        writes.put("patch a record", () -> c.send(patch("/api/transactions/" + ids.get(1)), body("patch", body("amount", 7))));
        writes.put("confirm", () -> c.post("/api/transactions/" + ids.get(2) + "/confirm", null));
        writes.put("unconfirm", () -> c.post("/api/transactions/" + ids.get(4) + "/unconfirm", null));
        writes.put("duplicate", () -> c.post("/api/transactions/" + ids.get(0) + "/duplicate", null));
        writes.put("delete a record", () -> c.send(delete("/api/transactions/" + ids.get(3)), null));
        writes.put("restore", () -> c.post("/api/transactions/restore", snapshot));
        writes.put("create a wallet", () -> c.post("/api/wallets", wallet));
        writes.put("edit a wallet", () -> c.send(put("/api/wallets/" + spare), wallet));
        writes.put("delete a wallet", () -> c.send(delete("/api/wallets/" + spare), null));
        writes.put("create a category", () -> c.post("/api/categories", category));
        writes.put("edit a category", () -> c.send(put("/api/categories/" + extra), category));
        writes.put("add a keyword", () -> c.post("/api/categories/" + extra + "/keywords", body("keyword", "새단어")));
        writes.put("delete a category", () -> c.send(delete("/api/categories/" + extra), null));
        for (Map.Entry<String, Callable<Response>> write : writes.entrySet()) {
            Response r = behindTheUsersRow(user, List.of(), write.getValue());
            assertThat(r.status()).as(write.getKey() + " " + r).isIn(200, 204);
        }
        // A sign-out changes that row itself: it waits before it reads it, so it builds on the change it waited for.
        int version = jdbc.queryForObject("SELECT session_version FROM users WHERE id = ?", Integer.class, user);
        assertThat(behindTheUsersRow(user, List.of("UPDATE users SET session_version = session_version + 1 WHERE id = ?"),
            () -> c.post("/api/auth/logout", null)).status()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT session_version FROM users WHERE id = ?", Integer.class, user))
            .isEqualTo(version + 2);
    }

    @Test
    void signUpAndLoginWaitForTheGuestAndTheAccount() throws Exception {
        signedUp("paul@example.test");
        String account = jdbc.queryForObject("SELECT id FROM users WHERE email = 'paul@example.test'", String.class);
        int n = 0;
        for (boolean byCookie : List.of(true, false)) {
            for (boolean signup : List.of(true, false)) {
                String guestId = UUID.randomUUID().toString();
                Client guest = new Client();
                guest.post("/api/auth/guest", body("guestId", guestId));
                Client browser = byCookie ? copyOf(guest) : new Client();
                // What was saved before the guest's row was free comes along: a wallet and a record in it.
                String late = "늦은 계좌 " + ++n;
                String email = signup ? "paul" + n + "@example.test" : "paul@example.test";
                Response r = behindTheUsersRow(userId(guest), List.of(
                        "INSERT INTO wallets (id, user_id, name, kind, created_at, updated_at) "
                            + "VALUES (UUID(), ?, '" + late + "', 'cash', NOW(6), NOW(6))",
                        "INSERT INTO transactions (id, user_id, type, amount, date, wallet_id, created_at, updated_at) "
                            + "SELECT UUID(), user_id, 'expense', 100, '2026-01-05', id, NOW(6), NOW(6) FROM wallets "
                            + "WHERE user_id = ? AND name = '" + late + "'"),
                    () -> browser.post("/api/auth/" + (signup ? "signup" : "login"),
                        body("email", email, "password", "test-pass-1234", "guestId", guestId)));
                assertThat(r.status()).as(r.body()).isEqualTo(200);
                assertThat(map(r).get("merged")).isEqualTo(1);
                assertThat(list(browser.get("/api/wallets"))).extracting(w -> w.get("name")).contains(late);
                assertThat(list(browser.get("/api/transactions?month=2026-01"))).extracting(t -> t.get("walletName")).contains(late);
                assertThat(guest.get("/api/auth/me").status()).isEqualTo(401);
            }
        }
        // A merge waits for the account too. Its sessions may end meanwhile: the one it opens still works.
        Client guest = new Client();
        guest.post("/api/auth/guest", body("guestId", UUID.randomUUID().toString()));
        Response r = behindTheUsersRow(account, List.of("UPDATE users SET session_version = session_version + 1 WHERE id = ?"),
            () -> guest.post("/api/auth/login", body("email", "paul@example.test", "password", "test-pass-1234")));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(userId(guest)).isEqualTo(account);
    }

    @Test
    void waitingTooLongIsAConflictAndChangesNothing() throws Exception {
        Client c = signedUp("rita@example.test");
        String cash = walletId(c, "cash");
        Client guest = new Client();
        guest.post("/api/auth/guest", body("guestId", UUID.randomUUID().toString()));
        create(guest, "type", "expense", "amount", 1000, "date", TODAY.toString(), "walletId", walletId(guest, "cash"));
        Client login = copyOf(guest);
        List<Response> answers;
        try (Connection holder = root(); PreparedStatement lock = holder.prepareStatement("SELECT id FROM users WHERE id = ? FOR UPDATE")) {
            holder.setAutoCommit(false);
            lock.setString(1, userId(c));
            assertThat(lock.executeQuery().next()).isTrue();
            answers = together(List.of(
                () -> c.post("/api/transactions", body("type", "expense", "amount", 1, "date", TODAY.toString(), "walletId", cash)),
                () -> login.post("/api/auth/login", body("email", "rita@example.test", "password", "test-pass-1234"))));
            holder.rollback();
        }
        assertThat(answers).extracting(Response::status).containsOnly(409);
        assertThat(answers).extracting(r -> map(r).get("error")).containsOnly("저장하지 못했어요. 다시 시도해 주세요.");
        String month = "/api/transactions?month=" + TODAY.toString().substring(0, 7);
        assertThat(list(c.get(month))).isEmpty();
        assertThat(list(guest.get(month))).hasSize(1);
    }

    @Test
    void keywordsAndTagsAreStoredTheWayTheParserReadsThem() throws Exception {
        Client c = signedUp("nina@example.test");
        // 생활 owns GS25: with a space or in another case it is the same word to the parser.
        String food = categoryId(c, "식비");
        for (String word : List.of("GS25", "gs 25", "Gs 2 5")) {
            assertThat(c.post("/api/categories/" + food + "/keywords", body("keyword", word)).status()).as(word).isEqualTo(400);
        }
        assertThat(c.post("/api/categories", body("kind", "expense", "name", "새 분류", "icon", "📦", "color", "#64748b",
            "keywords", List.of("Zeta", "zeta", "z eta", "eta"))).status()).isEqualTo(200);
        assertThat(list(c.get("/api/categories")).stream().filter(x -> x.get("name").equals("새 분류")).findFirst().orElseThrow()
            .get("keywords")).isEqualTo(List.of("Zeta", "eta"));
        // Every leading # goes at once, so undoing a delete brings back exactly the same tag.
        String id = create(c, "type", "expense", "amount", 1000, "date", TODAY.toString(), "walletId", walletId(c, "cash"),
            "tags", List.of("##여행", "# 출장", "#"));
        Response deleted = c.send(delete("/api/transactions/" + id), null);
        assertThat(map(deleted).get("tags")).isEqualTo(List.of("여행", "출장"));
        assertThat(c.post("/api/transactions/restore", map(deleted)).status()).isEqualTo(200);
        assertThat(list(c.get("/api/transactions?month=" + TODAY.toString().substring(0, 7))).getFirst().get("tags"))
            .isEqualTo(List.of("여행", "출장"));
        // A search that starts with # is that tag and nothing else; any other text looks inside words.
        create(c, "type", "expense", "amount", 2000, "date", TODAY.toString(), "walletId", walletId(c, "cash"),
            "memo", "출장 식비", "tags", List.of("출장비"));
        String month = "/api/transactions?month=" + TODAY.toString().substring(0, 7);
        for (String q : List.of("#출장", "##출장", "# 출장")) {
            assertThat(list(c.send(MockMvcRequestBuilders.get(month).param("q", q), null))).singleElement()
                .extracting("id").isEqualTo(id);
        }
        assertThat(list(c.send(MockMvcRequestBuilders.get(month).param("q", "출장"), null))).hasSize(2);
        assertThat(list(c.send(MockMvcRequestBuilders.get(month).param("q", "#"), null))).hasSize(2);

        // Older data may hold one word in two categories, spaced differently: other edits still go through.
        jdbc.update("INSERT INTO category_keywords (category_id, position, keyword) "
            + "SELECT ?, COUNT(*), 'GS 25' FROM category_keywords WHERE category_id = ?", food, food);
        List<Object> words = new ArrayList<>((List<?>) list(c.get("/api/categories")).stream()
            .filter(x -> x.get("id").equals(food)).findFirst().orElseThrow().get("keywords"));
        assertThat(words).contains("GS 25");
        assertThat(c.send(put("/api/categories/" + food), body("kind", "expense", "name", "식비 2", "icon", "🍚",
            "color", "#64748b", "keywords", words)).status()).isEqualTo(204);
        words.add("택시");
        assertThat(c.send(put("/api/categories/" + food), body("kind", "expense", "name", "식비 3", "icon", "🍚",
            "color", "#64748b", "keywords", words)).status()).isEqualTo(400);
    }
}
