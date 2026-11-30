package com.moneytracker.service;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.BetaTextBlockParam;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.moneytracker.common.ApiException;
import com.moneytracker.common.Dates;
import com.moneytracker.common.Texts;
import com.moneytracker.config.AppProperties;
import com.moneytracker.dto.AiDtos.AiParseResult;
import com.moneytracker.dto.AiDtos.KeywordSuggestion;
import com.moneytracker.dto.AiDtos.ParsedEntry;
import com.moneytracker.dto.OverviewDtos.EntryCategory;
import com.moneytracker.dto.OverviewDtos.EntryContext;
import com.moneytracker.dto.OverviewDtos.EntryWallet;
import com.moneytracker.security.AuthUser;
import com.moneytracker.service.AiNormalizer.CategoryRef;
import com.moneytracker.service.AiNormalizer.Output;
import com.moneytracker.service.AiNormalizer.Refs;
import com.moneytracker.service.AiNormalizer.WalletRef;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * AI quick entry: one line of Korean ledger text → transaction drafts, through Claude with a
 * structured-output schema. Only offered when the rule parser isn't confident, and only run when the
 * user asks (Cmd/Ctrl+Enter). Nothing is saved here; the drafts go back to the quick-entry dialog.
 */
@Service
public class AiEntryService {

    private static final Logger log = LoggerFactory.getLogger(AiEntryService.class);

    /** Server-side refusal fallback is available on these model families (not on Haiku). */
    private static final Pattern FALLBACK_MODELS = Pattern.compile("^claude-(opus-5|fable-5|mythos-5|sonnet-5-5)");

    // Stable instructions in the system prompt; the user's wallets, categories and text go in the message.
    static final String SYSTEM_PROMPT = """
        You turn one line of Korean household-ledger text into transactions for a personal 가계부 app.

        - One line can hold several purchases ("점심 12000 커피 4500" is two expenses). Split them; never merge or invent any.
        - amount: integer won. Read Korean units: 4.5천 = 4500, 1만2천 = 12000, 만원 = 10000.
        - type: "expense" by default. "income" for 월급, 급여, 용돈, 환급, 판매, 이자 or a leading "+". "transfer" only when money moves between the user's own wallets: 카드값/카드대금 is bank → card, ATM 출금 is bank → cash.
        - date: YYYY-MM-DD. Resolve 오늘, 어제, 그제, weekdays and "11/2" against the given date. Never return a date after it.
        - wallet: the ref of the wallet the line names (by name, or by 카드 / 현금 / 통장). If none is named, use the default wallet. For a transfer, wallet is the source and toWallet the destination; otherwise toWallet is null.
        - category: the ref of the best category of the same kind (expense categories for expenses, income categories for income). null only when nothing fits; always null for transfers.
        - memo: the short description (store or item) without the amount, date or wallet words.
        - tags: only words written with #, without the #.
        - keywordSuggestions: for each transaction, if the word that decided its category (a store or item name like 올리브영 or 마라탕) is not already a keyword of any category, suggest it. At most 3. Never suggest generic words, amounts or dates.
        - If the line is not a transaction at all, return no transactions and put a one-sentence Korean reason in note. Otherwise note is null.""";

    private final AppProperties.Ai config;
    private final LedgerQueryService queries;
    private final JsonMapper json;
    private final Clock clock;
    private final AnthropicClient client;

    public AiEntryService(AppProperties props, LedgerQueryService queries, JsonMapper json, Clock clock) {
        this.config = props.ai();
        this.queries = queries;
        this.json = json;
        this.clock = clock;
        this.client = config.configured() ? buildClient(config) : null;
    }

    private static AnthropicClient buildClient(AppProperties.Ai config) {
        var builder = AnthropicOkHttpClient.builder();
        if (config.apiKey() != null && !config.apiKey().isBlank()) builder.apiKey(config.apiKey());
        else builder.authToken(config.authToken());
        return builder.build();
    }

    public AiParseResult parse(AuthUser user, String input) {
        String text = Texts.cut(Texts.trim(input), 300);
        if (text.isEmpty()) throw ApiException.badRequest("정리할 내용을 입력해 주세요.");
        if (client == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "AI를 쓰려면 backend/.env에 ANTHROPIC_API_KEY를 넣고 서버를 다시 시작해 주세요.");
        }

        EntryContext ctx = queries.entryContext(user);
        LocalDate today = Dates.today(clock);
        if (ctx.wallets().isEmpty()) throw ApiException.badRequest("먼저 계좌를 하나 만들어 주세요.");

        // Short refs instead of UUIDs: the schema only allows these, so the model can't invent an id.
        Map<String, WalletRef> walletRefs = new LinkedHashMap<>();
        Map<String, EntryWallet> walletByRef = new LinkedHashMap<>();
        for (EntryWallet w : ctx.wallets()) {
            String ref = "W" + (walletRefs.size() + 1);
            walletRefs.put(ref, new WalletRef(w.id(), w.kind()));
            walletByRef.put(ref, w);
        }
        Map<String, CategoryRef> categoryRefs = new LinkedHashMap<>();
        Map<String, EntryCategory> categoryByRef = new LinkedHashMap<>();
        for (EntryCategory c : ctx.categories()) {
            String ref = "C" + (categoryRefs.size() + 1);
            categoryRefs.put(ref, new CategoryRef(c.id(), c.kind(), c.name(), c.keywords()));
            categoryByRef.put(ref, c);
        }
        Refs refs = new Refs(walletRefs, categoryRefs);

        String defaultRef = walletRefs.entrySet().stream()
            .filter(e -> e.getValue().id().equals(ctx.defaultWalletId()))
            .map(Map.Entry::getKey).findFirst().orElse("W1");
        List<String> lines = new ArrayList<>();
        lines.add("오늘: " + today + " (" + today.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ")");
        lines.add("기본 계좌: " + defaultRef);
        lines.add("계좌:");
        walletByRef.forEach((ref, w) -> lines.add("- " + ref + " " + w.name() + " (" + w.kind() + ")"));
        lines.add("카테고리:");
        categoryByRef.forEach((ref, c) -> lines.add("- " + ref + " " + c.name() + " (" + c.kind() + ")"
            + (c.keywords().isEmpty() ? "" : " 키워드: " + String.join(", ", c.keywords().stream().limit(20).toList()))));
        lines.add("");
        lines.add("입력: " + text);

        MessageCreateParams.Builder params = MessageCreateParams.builder()
            .model(config.model())
            .maxTokens(4096L)
            // Simple extraction: low effort keeps it fast and cheap.
            .outputConfig(BetaOutputConfig.builder()
                .effort(BetaOutputConfig.Effort.LOW)
                .format(BetaJsonOutputFormat.builder().schema(schema(walletRefs.keySet(), categoryRefs.keySet())).build())
                .build())
            .systemOfBetaTextBlockParams(List.of(BetaTextBlockParam.builder()
                .text(SYSTEM_PROMPT)
                .cacheControl(BetaCacheControlEphemeral.builder().build())
                .build()))
            .addUserMessage(String.join("\n", lines));
        if (FALLBACK_MODELS.matcher(config.model()).find()) {
            // If the model declines, Anthropic retries on its recommended fallback inside the same call.
            params.addBeta("server-side-fallback-2026-07-01").fallbacksDefault();
        }

        BetaMessage response;
        try {
            response = client.beta().messages().create(params.build());
        } catch (UnauthorizedException e) {
            throw upstream("API 키가 올바르지 않아요. backend/.env를 확인해 주세요.", e);
        } catch (RateLimitException e) {
            throw upstream("요청이 많아요. 잠시 후 다시 시도해 주세요.", e);
        } catch (AnthropicServiceException e) {
            throw upstream("AI 요청이 실패했어요 (" + e.statusCode() + ").", e);
        } catch (AnthropicIoException e) {
            throw upstream("AI 서버에 연결하지 못했어요.", e);
        } catch (AnthropicException e) {
            throw upstream("AI 정리 중 문제가 생겼어요.", e);
        }

        if (response.stopReason().filter(BetaStopReason.REFUSAL::equals).isPresent()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AI가 이 내용은 정리하지 못했어요. 직접 입력해 주세요.");
        }
        String body = response.content().stream()
            .flatMap(block -> block.text().stream())
            .map(BetaTextBlock::text)
            .collect(Collectors.joining());
        Output output;
        try {
            output = json.readValue(body, Output.class);
        } catch (RuntimeException e) {
            log.warn("[ai] unreadable structured output: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 읽지 못했어요. 다시 시도해 주세요.");
        }

        List<ParsedEntry> transactions = AiNormalizer.transactions(output.transactions(), refs, today, ctx.defaultWalletId());
        List<KeywordSuggestion> suggestions = AiNormalizer.suggestions(output.keywordSuggestions(), refs);
        String note = output.note() != null ? output.note() : transactions.isEmpty() ? "거래로 읽을 수 있는 내용이 없어요." : null;
        return new AiParseResult(transactions, suggestions, note);
    }

    private static ApiException upstream(String message, Exception e) {
        log.error("[ai] quick entry failed", e);
        return new ApiException(HttpStatus.BAD_GATEWAY, message);
    }

    /**
     * The output schema, with the wallet and category refs as enums so the model can only answer
     * with ids it was shown. Every field is required; optional ones are nullable instead.
     */
    static BetaJsonOutputFormat.Schema schema(Iterable<String> walletRefs, Iterable<String> categoryRefs) {
        Map<String, Object> walletRef = Map.of("type", "string", "enum", list(walletRefs));
        List<String> categories = list(categoryRefs);
        Map<String, Object> categoryRef = categories.isEmpty()
            ? Map.of("type", "string")
            : Map.of("type", "string", "enum", categories);

        Map<String, Object> transaction = object(
            new String[] {"type", "amount", "date", "wallet", "toWallet", "category", "memo", "tags"},
            Map.of("type", "string", "enum", List.of("expense", "income", "transfer")),
            Map.of("type", "number"),
            Map.of("type", "string"),
            nullable(walletRef),
            nullable(walletRef),
            nullable(categoryRef),
            Map.of("type", "string"),
            Map.of("type", "array", "items", Map.of("type", "string")));
        Map<String, Object> suggestion = object(new String[] {"category", "keyword"}, categoryRef, Map.of("type", "string"));

        Map<String, Object> root = object(
            new String[] {"transactions", "keywordSuggestions", "note"},
            Map.of("type", "array", "items", transaction),
            Map.of("type", "array", "items", suggestion),
            nullable(Map.of("type", "string")));

        BetaJsonOutputFormat.Schema.Builder schema = BetaJsonOutputFormat.Schema.builder();
        root.forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
        return schema.build();
    }

    private static List<String> list(Iterable<String> values) {
        List<String> out = new ArrayList<>();
        values.forEach(out::add);
        return out;
    }

    private static Map<String, Object> nullable(Map<String, Object> schema) {
        return Map.of("anyOf", List.of(schema, Map.of("type", "null")));
    }

    @SafeVarargs
    private static Map<String, Object> object(String[] names, Map<String, Object>... properties) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) props.put(names[i], properties[i]);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", "object");
        out.put("properties", props);
        out.put("required", List.of(names));
        out.put("additionalProperties", false);
        return out;
    }
}
