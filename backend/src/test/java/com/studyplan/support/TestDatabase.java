package com.studyplan.support;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * 用仓库里的 sql/schema.sql + catalog.sql + seed.sql 准备测试库，保证测试跑的就是要交付的脚本。
 * 建表（DDL，慢）每次测试运行只做一次；之后每个测试前在一个事务里清空数据并重新导入 seed.sql（快）。
 */
public final class TestDatabase {

    private static volatile boolean schemaCreated;

    private TestDatabase() {
    }

    public static synchronized void reset(DataSource dataSource) {
        reset(dataSource, true);
    }

    /** 清空所有表、只导入基础数据（catalog.sql）：模拟"不导入演示数据"的全新部署 */
    public static synchronized void empty(DataSource dataSource) {
        reset(dataSource, false);
    }

    private static void reset(DataSource dataSource, boolean withSeed) {
        Path sqlDir = Path.of(System.getProperty("sql.dir", "../sql")).toAbsolutePath().normalize();
        try (Connection conn = dataSource.getConnection()) {
            String db = conn.getCatalog();
            if (db == null || !db.endsWith("_test")) {
                throw new IllegalStateException("为防止误删数据，只允许重建以 _test 结尾的库，当前连接的是：" + db);
            }
            if (!schemaCreated) {
                run(conn, sqlDir.resolve("schema.sql"));
                schemaCreated = true;
            }
            boolean autoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS = 0");
                for (String table : tables(conn, db)) {
                    st.execute("DELETE FROM `" + table + "`");
                }
                run(conn, sqlDir.resolve("catalog.sql"));
                if (withSeed) {
                    run(conn, sqlDir.resolve("seed.sql"));
                }
                conn.commit();
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                try (Statement st = conn.createStatement()) {
                    st.execute("SET FOREIGN_KEY_CHECKS = 1");
                }
                conn.setAutoCommit(autoCommit);
            }
        } catch (Exception e) {
            throw new IllegalStateException("准备测试库失败：" + e.getMessage(), e);
        }
    }

    private static List<String> tables(Connection conn, String db) throws Exception {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = conn.createStatement().executeQuery(
                "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = '" + db + "' AND TABLE_TYPE = 'BASE TABLE'")) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        }
        return names;
    }

    private static void run(Connection conn, Path script) {
        if (!Files.exists(script)) {
            throw new IllegalStateException("找不到 " + script + "（可用 -Dsql.dir=... 指定 sql 目录）");
        }
        ScriptUtils.executeSqlScript(conn, new EncodedResource(new FileSystemResource(script), StandardCharsets.UTF_8));
    }
}
