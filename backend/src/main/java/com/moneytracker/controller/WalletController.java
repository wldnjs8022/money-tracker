package com.moneytracker.controller;

import com.moneytracker.dto.TransactionDtos.IdResponse;
import com.moneytracker.dto.WalletDtos.WalletInput;
import com.moneytracker.dto.WalletDtos.WalletView;
import com.moneytracker.security.AuthUser;
import com.moneytracker.service.LedgerQueryService;
import com.moneytracker.service.WalletService;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wallets")
public class WalletController {

    private final WalletService wallets;
    private final LedgerQueryService queries;

    public WalletController(WalletService wallets, LedgerQueryService queries) {
        this.wallets = wallets;
        this.queries = queries;
    }

    @GetMapping
    public List<WalletView> list(
        @AuthenticationPrincipal AuthUser user, @RequestParam(defaultValue = "true") boolean includeArchived) {
        return queries.wallets(user, includeArchived);
    }

    @PostMapping
    public IdResponse create(@AuthenticationPrincipal AuthUser user, @RequestBody WalletInput body) {
        return new IdResponse(wallets.create(user, body));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> update(
        @AuthenticationPrincipal AuthUser user, @PathVariable String id, @RequestBody WalletInput body) {
        wallets.update(user, id, body);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        wallets.delete(user, id);
        return ResponseEntity.noContent().build();
    }
}
