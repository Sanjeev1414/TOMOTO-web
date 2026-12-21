package com.tomato.live.common;

import java.util.Collection;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds a Postgres array literal like {id1,id2} from UUIDs, used as CAST(:ids AS uuid[]).
 * Safe from SQL injection: UUID.toString() only contains hex digits and dashes,
 * and the value is still sent as a bind parameter, never concatenated into SQL.
 */
public final class PgArrays {

    private PgArrays() {
    }

    public static String uuidArray(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }
}
