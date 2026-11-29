package com.moneytracker.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    @RestController
    static class Failing {

        @GetMapping("/lock")
        String lock() {
            throw new CannotAcquireLockException("deadlock, or a wait that timed out");
        }

        @GetMapping("/constraint")
        String constraint() {
            throw new DataIntegrityViolationException("duplicate key");
        }

        @GetMapping("/bug")
        String bug() {
            throw new IllegalStateException("bug");
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Failing())
        .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void collidingWritesAreConflictsAndBugsAreNot() throws Exception {
        String again = "{\"error\":\"저장하지 못했어요. 다시 시도해 주세요.\"}";
        for (String path : new String[] {"/lock", "/constraint"}) {
            mvc.perform(get(path).accept(MediaType.APPLICATION_JSON)).andExpect(status().isConflict()).andExpect(content().json(again));
        }
        mvc.perform(get("/bug").accept(MediaType.APPLICATION_JSON)).andExpect(status().isInternalServerError());
    }
}
