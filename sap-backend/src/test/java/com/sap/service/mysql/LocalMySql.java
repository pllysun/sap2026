package com.sap.service.mysql;

import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 只创建自己的 mysqld，不接收现有库的 URL、账号或数据目录。目录由 JUnit @TempDir 清理。 */
final class LocalMySql implements AutoCloseable {
    private Process server;
    private DataSource running;

    DataSource start(Path dir) throws Exception {
        var log = dir.resolve("mysql.log").toFile();
        System.out.println("MySQL temp directory: " + dir);
        var command = new ArrayList<>(List.of(System.getProperty("mysqld", "mysqld"),
                "--no-defaults", "--datadir=" + dir.resolve("data"), "--secure-file-priv=NULL"));
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        if (windows) command.addAll(List.of("--console", "--no-monitor"));
        var builder = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        command.add("--initialize-insecure");
        server = builder.start();
        if (!server.waitFor(60, TimeUnit.SECONDS) || server.exitValue() != 0) {
            throw new IOException(new String(Files.readAllBytes(log.toPath())));
        }

        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        String password = UUID.randomUUID().toString();
        var init = Files.writeString(dir.resolve("init.sql"),
                "ALTER USER 'root'@'localhost' IDENTIFIED BY '" + password + "';\n" +
                "CREATE DATABASE study_it CHARACTER SET utf8mb4;\n");
        command.removeLast();
        command.addAll(List.of("--bind-address=127.0.0.1", "--port=" + port, "--mysqlx=OFF",
                "--skip-log-bin", "--log-output=TABLE", "--init-file=" + init));
        if (!windows) command.add("--socket=" + dir.resolve("mysql.sock"));
        server = builder.start();
        var source = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + port +
                "/study_it?connectTimeout=1000&socketTimeout=20000", "root", password);
        for (int i = 0; i < 120 && server.isAlive(); i++) {
            try (var connection = source.getConnection()) {
                System.out.println("MySQL " + connection.getMetaData().getDatabaseProductVersion());
                running = source;
                Files.delete(init);
                return source;
            } catch (SQLException starting) {
                Thread.sleep(250);
            }
        }
        throw new IOException(new String(Files.readAllBytes(log.toPath())));
    }

    @Override public void close() throws Exception {
        if (server == null || !server.isAlive()) return;
        try {
            if (running != null) {
                try (var connection = running.getConnection(); var statement = connection.createStatement()) {
                    statement.execute("SHUTDOWN");
                }
                server.waitFor(15, TimeUnit.SECONDS);
            }
        } finally {
            if (server.isAlive()) server.destroyForcibly().waitFor();
        }
    }
}
