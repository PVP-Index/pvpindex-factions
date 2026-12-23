package com.pvpindex.factions.data;

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;
import java.util.logging.Logger;
import javax.sql.DataSource;

/** Optional aggregate SQL timing. No SQL text or parameters are logged. */
final class SqlMetricsDataSource implements DataSource {
    private final DataSource delegate;
    private final Logger logger;
    private final LongAdder queries = new LongAdder();
    private final LongAdder queryNanos = new LongAdder();
    private final LongAdder acquisitions = new LongAdder();
    private final LongAdder waitNanos = new LongAdder();
    private final LongAccumulator maxQueryNanos = new LongAccumulator(Long::max, 0);
    private final AtomicLong lastReport = new AtomicLong(System.nanoTime());

    SqlMetricsDataSource(final DataSource delegate, final Logger logger) {
        this.delegate = delegate;
        this.logger = logger;
    }

    @Override
    public Connection getConnection() throws SQLException {
        final long start = System.nanoTime();
        try {
            return wrapConnection(delegate.getConnection());
        } finally {
            acquisitions.increment();
            waitNanos.add(System.nanoTime() - start);
        }
    }

    @Override
    public Connection getConnection(final String user, final String password) throws SQLException {
        final long start = System.nanoTime();
        try {
            return wrapConnection(delegate.getConnection(user, password));
        } finally {
            acquisitions.increment();
            waitNanos.add(System.nanoTime() - start);
        }
    }

    private Connection wrapConnection(final Connection connection) {
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class},
            (proxy, method, args) -> {
                final Object result = invoke(connection, method, args);
                if (result instanceof CallableStatement statement) {
                    return wrapStatement(statement, CallableStatement.class);
                }
                if (result instanceof PreparedStatement statement) {
                    return wrapStatement(statement, PreparedStatement.class);
                }
                if (result instanceof Statement statement) {
                    return wrapStatement(statement, Statement.class);
                }
                return result;
            });
    }

    private Object wrapStatement(final Statement statement, final Class<?> type) {
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            if (!method.getName().startsWith("execute")) {
                return invoke(statement, method, args);
            }
            final long start = System.nanoTime();
            try {
                return invoke(statement, method, args);
            } finally {
                final long elapsed = System.nanoTime() - start;
                queries.increment();
                queryNanos.add(elapsed);
                maxQueryNanos.accumulate(elapsed);
                reportIfDue();
            }
        });
    }

    private static Object invoke(final Object target, final Method method, final Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    DatabaseDiagnostics.SqlTiming snapshot() {
        final long count = queries.sum();
        final long connections = acquisitions.sum();
        return new DatabaseDiagnostics.SqlTiming(count, connections,
            count == 0 ? 0 : queryNanos.sum() / 1_000_000.0 / count,
            connections == 0 ? 0 : waitNanos.sum() / 1_000_000.0 / connections);
    }

    long executionCount() {
        return queries.sum();
    }

    private void reportIfDue() {
        final long now = System.nanoTime();
        final long previous = lastReport.get();
        if (now - previous < TimeUnit.SECONDS.toNanos(60) || !lastReport.compareAndSet(previous, now)) {
            return;
        }
        final long count = queries.sumThenReset();
        final long connections = acquisitions.sumThenReset();
        final double averageMs = count == 0 ? 0 : queryNanos.sumThenReset() / 1_000_000.0 / count;
        final double waitMs = connections == 0 ? 0 : waitNanos.sumThenReset() / 1_000_000.0 / connections;
        logger.info(String.format(java.util.Locale.ROOT,
            "SQL metrics over %.1fs: %d executions, avg %.3fms, max %.3fms, %d acquisitions, avg wait %.3fms",
            (now - previous) / 1_000_000_000.0, count, averageMs, maxQueryNanos.getThenReset() / 1_000_000.0,
            connections, waitMs));
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(final PrintWriter writer) throws SQLException {
        delegate.setLogWriter(writer);
    }

    @Override
    public void setLoginTimeout(final int seconds) throws SQLException {
        delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(final Class<T> type) throws SQLException {
        return type.isInstance(this) ? type.cast(this) : delegate.unwrap(type);
    }

    @Override
    public boolean isWrapperFor(final Class<?> type) throws SQLException {
        return type.isInstance(this) || delegate.isWrapperFor(type);
    }
}
