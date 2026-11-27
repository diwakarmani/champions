package com.propertyapp.dto.common;

/**
 * The phone an enquiry must carry (ADR-0007 Amendment 3): digits, spaces and + ( ) - . only, 10 to 15
 * digits, at most 20 characters. The web and mobile forms apply the same rule.
 */
public final class EnquiryPhone {

    public static final String PATTERN = "^(?=(?:[^0-9]*[0-9]){10,15}[^0-9]*$)[0-9+()\\-. ]{1,20}$";
    public static final String REQUIRED = "Phone is required";
    public static final String INVALID = "Enter a phone number with 10 to 15 digits";

    private EnquiryPhone() {
    }
}
