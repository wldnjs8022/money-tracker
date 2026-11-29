package com.moneytracker.controller;

import com.moneytracker.dto.TransactionDtos.DeletedTransaction;
import com.moneytracker.dto.TransactionDtos.IdResponse;
import com.moneytracker.dto.TransactionDtos.PatchRequest;
import com.moneytracker.dto.TransactionDtos.TransactionRequest;
import com.moneytracker.dto.TransactionDtos.TransactionRow;
import com.moneytracker.security.AuthUser;
import com.moneytracker.service.LedgerQueryService;
import com.moneytracker.service.TransactionService;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactions;
    private final LedgerQueryService queries;

    public TransactionController(TransactionService transactions, LedgerQueryService queries) {
        this.transactions = transactions;
        this.queries = queries;
    }

    /** A month (default this month) or an inclusive from/to range, with the 기록 page's filters. */
    @GetMapping
    public List<TransactionRow> list(
        @AuthenticationPrincipal AuthUser user,
        @RequestParam(required = false) String month,
        @RequestParam(required = false) String from,
        @RequestParam(required = false) String to,
        @RequestParam(required = false) String view,
        @RequestParam(required = false) String type,
        @RequestParam(required = false) String walletId,
        @RequestParam(required = false) String categoryId,
        @RequestParam(required = false) String q) {
        return queries.list(user, queries.filters(view, month, from, to, type, walletId, categoryId, q));
    }

    @PostMapping
    public IdResponse create(@AuthenticationPrincipal AuthUser user, @RequestBody TransactionRequest body) {
        return new IdResponse(transactions.create(user, body));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> update(
        @AuthenticationPrincipal AuthUser user, @PathVariable String id, @RequestBody TransactionRequest body) {
        transactions.update(user, id, body);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}")
    public ResponseEntity<Void> patch(
        @AuthenticationPrincipal AuthUser user, @PathVariable String id, @RequestBody PatchRequest body) {
        transactions.patch(user, id, body.patch(), Boolean.TRUE.equals(body.confirm()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/confirm")
    public ResponseEntity<Void> confirm(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        transactions.confirm(user, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/unconfirm")
    public ResponseEntity<Void> unconfirm(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        transactions.unconfirm(user, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/duplicate")
    public IdResponse duplicate(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        return new IdResponse(transactions.duplicate(user, id));
    }

    @DeleteMapping("/{id}")
    public DeletedTransaction delete(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        return transactions.delete(user, id);
    }

    @PostMapping("/restore")
    public IdResponse restore(@AuthenticationPrincipal AuthUser user, @RequestBody DeletedTransaction body) {
        return new IdResponse(transactions.restore(user, body));
    }
}
