package com.propertyhub.listing.application;

import com.propertyhub.listing.domain.Facing;
import com.propertyhub.listing.domain.Furnishing;
import com.propertyhub.listing.domain.OwnershipType;
import com.propertyhub.listing.domain.PossessionStatus;
import com.propertyhub.listing.domain.PropertyType;
import com.propertyhub.listing.domain.TransactionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Contract schema {@code PropertyInput}: request body of create/update and the {@code details} of
 * {@code PropertyDetail}. {@code version} is required on update (optimistic locking).
 */
public record PropertyInput(
    @NotNull TransactionType transactionType,
    @NotNull PropertyType propertyType,
    @NotBlank @Size(min = 10, max = 150) String title,
    @Size(max = 5000) String description,
    @NotBlank @Size(max = 100) String citySlug,
    @NotBlank @Size(max = 100) String localitySlug,
    @Size(max = 300) String addressLine,
    @Size(max = 150) String landmark,
    @Pattern(regexp = "^[1-9][0-9]{5}$") String pincode,
    @DecimalMin("-90") @DecimalMax("90") @Digits(integer = 2, fraction = 6) BigDecimal latitude,
    @DecimalMin("-180") @DecimalMax("180") @Digits(integer = 3, fraction = 6) BigDecimal longitude,
    Boolean showExactLocation,
    @NotNull @Min(1) Long price,
    Boolean priceNegotiable,
    @PositiveOrZero Long maintenanceMonthly,
    @PositiveOrZero Long securityDeposit,
    @NotNull @Valid AreaInput area,
    @Min(0) @Max(20) Integer bedrooms,
    @Min(0) @Max(20) Integer bathrooms,
    @Min(-32768) @Max(32767) Integer floorNumber,
    @Min(0) @Max(65535) Integer totalFloors,
    Furnishing furnishing,
    Facing facing,
    PossessionStatus possessionStatus,
    LocalDate availableFrom,
    OwnershipType ownershipType,
    @Size(max = 100) List<@NotBlank @Size(max = 50) String> amenities,
    Map<String, Object> attributes,
    Integer version) {}
