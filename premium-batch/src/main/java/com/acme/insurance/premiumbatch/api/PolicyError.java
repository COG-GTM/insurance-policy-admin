package com.acme.insurance.premiumbatch.api;

/** A policy whose PREMIUMS insert failed (counted in policiesError). */
public record PolicyError(String policyNumber, String sqlState, String message) {
}
