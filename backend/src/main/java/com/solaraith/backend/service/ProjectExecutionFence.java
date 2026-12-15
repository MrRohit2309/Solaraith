package com.solaraith.backend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.UncategorizedSQLException;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/**
 * One shared session lock per executing worker, independent of its short database
 * transactions. A late remote response can still update the reservation after
 * cancellation, so the last provider thread releases the worker's connection.
 */
final class ProjectExecutionFence implements AutoCloseable {
    private final Connection connection;
    private final long key;
    private int holders = 1;

    private ProjectExecutionFence(Connection connection, UUID project) {
        this.connection = connection;
        this.key = key(project);
    }

    // Single-bigint locks occupy a separate namespace from the dispatcher's two-int lock.
    private static long key(UUID project) {
        return project.getMostSignificantBits() ^ project.getLeastSignificantBits();
    }

    static boolean tryDelete(JdbcTemplate db, UUID project) {
        return Boolean.TRUE.equals(db.queryForObject(
                "select pg_try_advisory_xact_lock(?)", Boolean.class, key(project)));
    }

    static ProjectExecutionFence enter(JdbcTemplate db, UUID project) {
        // In-memory provider unit tests have no datasource.
        if (db == null) return new ProjectExecutionFence(null, project);
        try {
            var fence = new ProjectExecutionFence(db.getDataSource().getConnection(), project);
            try {
                fence.execute("select pg_advisory_lock_shared(?)");
                return fence;
            } catch (SQLException failure) {
                fence.discard();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new UncategorizedSQLException("Acquire project execution lock", null, failure);
        }
    }

    synchronized ProjectExecutionFence retain() {
        if (holders == 0) throw new IllegalStateException("Project execution ended.");
        holders++;
        return this;
    }

    private void execute(String sql) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, key);
            statement.execute();
        }
    }

    @Override
    public synchronized void close() {
        if (--holders > 0 || connection == null) return;
        try {
            execute("select pg_advisory_unlock_shared(?)");
            connection.close();
        } catch (SQLException failure) {
            discard();
            throw new UncategorizedSQLException("Release project execution lock", null, failure);
        }
    }

    private void discard() {
        // Never put a potentially locked session back in the pool.
        try {
            connection.abort(Runnable::run);
        } catch (SQLException failure) {
            throw new UncategorizedSQLException("Discard project execution connection", null, failure);
        }
    }
}
