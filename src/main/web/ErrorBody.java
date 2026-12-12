package web;

public record ErrorBody(int status, String title, String detail) {
}
