package com.sharkbuz.support.api;

import com.sharkbuz.support.domain.SupportService;
import com.sharkbuz.support.domain.SupportService.CaseView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/support/cases")
@RequiredArgsConstructor
public class SupportController {
    private final SupportService support;

    public record OpenCaseRequest(@NotBlank @Size(max = 160) String subject, String category,
                                  @Size(max = 24) String orderNumber, @NotBlank @Size(max = 3000) String message) {
    }

    public record ReplyRequest(@NotBlank @Size(max = 3000) String message, boolean internal) {
    }

    @GetMapping
    public List<CaseView> mine() {
        return support.mine();
    }

    @PostMapping
    public CaseView open(@Valid @RequestBody OpenCaseRequest r) {
        return support.open(r.subject(), r.category(), r.orderNumber(), r.message());
    }

    @GetMapping("/{id}")
    public CaseView get(@PathVariable UUID id) {
        return support.get(id);
    }

    @PostMapping("/{id}/messages")
    public CaseView reply(@PathVariable UUID id, @Valid @RequestBody ReplyRequest r) {
        return support.reply(id, r.message(), r.internal());
    }
}
