package dslynko.utils;

import lombok.Data;
import org.codehaus.plexus.util.StringUtils;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Objects;

@Data
public class GitLogEntry {

    public static final GitLogEntry EMPTY = new GitLogEntry(-1, Instant.EPOCH, null, null, null, null);

    private final int index;
    private final Instant timestamp;
    private final String hash;
    private final String author;
    private final String authorEmail;
    private final String message;

    public String getShortHash() {
        return StringUtils.substring(hash, 0, 7);
    }

    public String formatMetadata(String format) {
        var buildOdt = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        var commitOdt = timestamp.atOffset(buildOdt.getOffset());
        var metadata = new HashMap<String, String>();
        metadata.put("git.commit.timestamp", timestamp.toEpochMilli() + "");
        metadata.put("git.commit.timestamp.iso", commitOdt.toString());
        metadata.put("git.commit.timestamp.iso.utc", timestamp.toString());
        metadata.put("git.commit.timestamp.iso.local", commitOdt.toLocalDateTime().toString());
        metadata.put("git.commit.hash", Objects.toString(hash, "null"));
        metadata.put("git.commit.hash.short", Objects.toString(getShortHash(), "null"));
        metadata.put("git.commit.author", Objects.toString(author, "null"));
        metadata.put("git.commit.author.email", Objects.toString(authorEmail, "null"));
        metadata.put("git.commit.message", Objects.toString(message, "null"));
        metadata.put("build.timestamp", String.valueOf(buildOdt.toEpochSecond()));
        metadata.put("build.timestamp.iso", buildOdt.toString());
        metadata.put("build.timestamp.iso.utc", buildOdt.toInstant().toString());
        metadata.put("build.timestamp.iso.local", buildOdt.toLocalDateTime().toString());

        return Interpolation.interpolate(format, metadata);
    }
}
