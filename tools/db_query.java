/*
 * db_query.java — one-shot SQL runner for the verification scripts.
 *
 * The XAMPP command-line client cannot authenticate against this MySQL server
 * (its bundled client library lacks the server's authentication plugin), and the
 * scripts need to inspect rows without a client. This uses the driver the
 * application itself uses, so what the scripts read is exactly what the backend
 * sees.
 *
 * Usage (Git Bash):
 *   java -cp "$MYSQL_JAR" tools/db_query.java "SELECT COUNT(*) FROM app_data.complaints"
 *   java -cp "$MYSQL_JAR" tools/db_query.java --exec "UPDATE ..."   # statements with no output
 *
 * Environment: DB_URL, DB_USERNAME, DB_PASSWORD (same names the backend uses).
 * The default password is intentionally empty to match the local WAMP-style
 * MySQL the project targets; pass DB_PASSWORD to override.
 */

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;

public final class db_query {

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.println("usage: db_query [--exec] \"<sql>\"");
            System.exit(2);
        }
        boolean exec = "--exec".equals(args[0]);
        String sql = exec ? args[1] : args[0];

        String url = env("DB_URL", "jdbc:mysql://localhost:3306/app_data");
        String user = env("DB_USERNAME", "root");
        String password = env("DB_PASSWORD", "");

        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            if (exec) {
                int affected = statement.executeUpdate(sql);
                System.out.println("updated=" + affected);
                return;
            }
            /* Print a tab-separated table so a shell script can cut fields. */
            boolean hasRows = statement.execute(sql);
            if (!hasRows) {
                System.out.println("updated=" + statement.getUpdateCount());
                return;
            }
            try (ResultSet rows = statement.getResultSet()) {
                ResultSetMetaData meta = rows.getMetaData();
                StringBuilder header = new StringBuilder();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    header.append(i > 1 ? "\t" : "").append(meta.getColumnLabel(i));
                }
                System.out.println(header);
                while (rows.next()) {
                    StringBuilder line = new StringBuilder();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        Object value = rows.getObject(i);
                        line.append(i > 1 ? "\t" : "").append(value == null ? "" : value);
                    }
                    System.out.println(line);
                }
            }
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private db_query() {
    }
}
