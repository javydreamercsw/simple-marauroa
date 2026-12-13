package simple.server;

import org.junit.Test;
import static org.junit.Assert.assertFalse;

public class DefaultINIGeneratorTest {

    @Test
    public void defaultJdbcUrlOmitsSettingsRemovedFromH2Version2() {
        DefaultINIGenerator generator = new DefaultINIGenerator();

        String jdbcUrl = (String) generator.defaults.get("jdbc_url");

        assertFalse(jdbcUrl, jdbcUrl.contains("CREATE="));
        assertFalse(jdbcUrl, jdbcUrl.contains("MVCC"));
        assertFalse(jdbcUrl, jdbcUrl.contains("LOCK_MODE"));
        assertFalse(jdbcUrl, jdbcUrl.contains("DB_CLOSE_ON_EXIT=FALSE"));
    }
}
