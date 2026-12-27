package com.kubo.model.files;

import java.util.List;
import java.util.Objects;

/**
 * The content of one folder, or why it could not be read.
 *
 * @param truncated true when the folder holds more entries than Kubo reads at once
 * @param error     empty when the folder was read
 * @param answered  false when the server said nothing of it: what was read of it before still stands
 */
public record DirectoryListing(String path, List<RemoteEntry> entries, boolean truncated, String error,
                               boolean answered) {

    public DirectoryListing {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(error, "error");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    public DirectoryListing(String path, List<RemoteEntry> entries, boolean truncated, String error) {
        this(path, entries, truncated, error, true);
    }

    /** The server said why it does not show it. */
    public static DirectoryListing failed(String path, String error) {
        return new DirectoryListing(path, List.of(), false, error);
    }

    /** The server did not answer. */
    public static DirectoryListing unread(String path, String why) {
        return new DirectoryListing(path, List.of(), false, why == null || why.isBlank()
                ? com.kubo.i18n.Words.t("the server did not answer") : why, false);
    }

    public boolean failed() {
        return !error.isEmpty();
    }
}
