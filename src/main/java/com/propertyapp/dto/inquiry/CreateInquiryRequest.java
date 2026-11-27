package com.propertyapp.dto.inquiry;

import com.propertyapp.dto.common.EnquiryPhone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateInquiryRequest {

    @NotNull(message = "Property ID is required")
    private Long propertyId;

    @NotBlank(message = "Name is required")
    @Size(max = 100)
    private String name;

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email")
    @Size(max = 100)
    private String email;

    @NotBlank(message = EnquiryPhone.REQUIRED)
    @Pattern(regexp = EnquiryPhone.PATTERN, message = EnquiryPhone.INVALID)
    private String phone;

    @NotBlank(message = "Message is required")
    @Size(min = 5, message = "Message must be at least 5 characters")
    private String message;
}
