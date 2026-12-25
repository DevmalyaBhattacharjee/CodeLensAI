package com.codelensai.backend.controllers;

import com.codelensai.backend.dto.DiscoveryResponse;
import com.codelensai.backend.security.CurrentUser;
import com.codelensai.backend.services.github.DiscoveryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/github")
public class GithubController {
    private final CurrentUser currentUser;
    private final DiscoveryService discovery;

    public record Request(@NotBlank @Size(max = 256) String input) {}

    @PostMapping("/discover")
    public DiscoveryResponse discover(@Valid @RequestBody Request request) {
        return discovery.discover(currentUser.require().getId(), request.input());
    }
}
