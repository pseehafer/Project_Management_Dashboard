package com.pmd.common;

/** JSON body of every error response: a stable code for the frontend, and a message for people. */
public record ApiError(String error, String message) {
}
