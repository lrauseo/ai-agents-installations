package io.lrsoftwares.context;

final class ApiError extends RuntimeException {
    final int status;

    ApiError(int status, String detail) {
        super(detail);
        this.status = status;
    }

    static ApiError invalid(String detail) {
        return new ApiError(400, detail);
    }
}
