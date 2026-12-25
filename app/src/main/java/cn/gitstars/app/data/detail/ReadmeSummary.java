package cn.gitstars.app.data.detail;

/** Empty summary is a valid response, including when the upstream fetch failed. */
public record ReadmeSummary(String fullName, String summary, String sourceUrl) {}
