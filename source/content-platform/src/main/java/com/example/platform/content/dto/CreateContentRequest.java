package com.example.platform.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * CreateContentRequest — DTO cho POST /api/v1/content.
 *
 * <p>Validation ở DTO layer (không ở entity) — Separation of Concerns:
 * Entity mapping DB, DTO validate input từ client.
 *
 * <p>Record immutable → request data không bị modify sau khi parse.
 */
public record CreateContentRequest(
        @NotBlank(message = "Title is required")
        @Size(max = 300, message = "Title must be <= 300 characters")
        String title,

        @NotBlank(message = "Body is required")
        String body,

        @NotNull(message = "Author ID is required")
        Long authorId
) {
}
