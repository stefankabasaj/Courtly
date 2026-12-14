package com.stefankabasaj.courtly.dto.request;

import com.stefankabasaj.courtly.entity.Court;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CourtRequest(
        @NotBlank(message = "Court name is required")
        @Size(max = 100, message = "Name must be 100 characters or less")
        String name,

        @NotNull(message = "Surface type is required")
        Court.Surface surface,

        @NotNull(message = "Price per hour is required")
        @DecimalMin(value = "0.01", message = "Price must be greater than zero")
        @DecimalMax(value = "24999999.99", message = "Price is too high for a four-hour reservation")
        @Digits(integer = 8, fraction = 2, message = "Price must have at most two decimal places")
        BigDecimal pricePerHour
) {}
