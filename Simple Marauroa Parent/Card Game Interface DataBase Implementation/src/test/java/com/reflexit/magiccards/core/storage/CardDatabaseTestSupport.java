package com.reflexit.magiccards.core.storage;

import com.reflexit.magiccards.core.model.storage.db.DBException;
import com.reflexit.magiccards.core.storage.database.Card;
import com.reflexit.magiccards.core.storage.database.CardAttribute;
import com.reflexit.magiccards.core.storage.database.CardCollection;
import com.reflexit.magiccards.core.storage.database.CardCollectionHasCard;
import com.reflexit.magiccards.core.storage.database.CardCollectionType;
import com.reflexit.magiccards.core.storage.database.CardHasCardAttribute;
import com.reflexit.magiccards.core.storage.database.CardPK;
import com.reflexit.magiccards.core.storage.database.CardSet;
import com.reflexit.magiccards.core.storage.database.CardSetPK;
import com.reflexit.magiccards.core.storage.database.CardType;
import com.reflexit.magiccards.core.storage.database.Game;
import com.reflexit.magiccards.core.storage.database.controller.CardAttributeJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardCollectionHasCardJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardCollectionJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardCollectionTypeJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardHasCardAttributeJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardSetJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardTypeJpaController;
import com.reflexit.magiccards.core.storage.database.controller.GameJpaController;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import jakarta.persistence.EntityManagerFactory;
import org.h2.tools.RunScript;

/** Test-only database setup. All H2 files live below a caller-provided directory. */
public final class CardDatabaseTestSupport {

    public static final String FIXTURE_RESOURCE = "/legacy-card-database/eclipselink-2.7.7.sql";
    public static final String USER = "root";
    public static final String PASSWORD = "card_manager";
    public static final List<String> MAPPED_TABLES = List.of(
            "game", "card_type", "card_set", "card", "card_attribute",
            "card_has_card_attribute", "card_collection_type", "card_collection",
            "card_collection_has_card", "card_set_has_card", "card_id");

    private CardDatabaseTestSupport() {
    }

    static String databaseUrl(Path databaseDirectory) throws IOException {
        Path root = databaseDirectory.toAbsolutePath().normalize();
        Files.createDirectories(root);
        return "jdbc:h2:file:" + root.resolve("card_manager").toString() + ";NON_KEYWORDS=VALUE";
    }

    /**
     * Copy the retained capture into a fresh directory. Before parent integration,
     * the explicit capture directory is required; afterwards the committed resource is used.
     */
    static Path copyLegacyDatabase(Path destinationDirectory) throws IOException {
        if (!Files.isDirectory(destinationDirectory)) {
            throw new IOException("Missing direct-copy destination: " + destinationDirectory);
        }
        try (java.util.stream.Stream<Path> entries = Files.list(destinationDirectory)) {
            if (entries.findFirst().isPresent()) {
                throw new IOException("Direct-copy destination must be empty: " + destinationDirectory);
            }
        }
        Path source;
        String requested = System.getProperty("legacyCardCaptureDirectory");
        if (requested != null) {
            source = Path.of(requested).toAbsolutePath().normalize().resolve("card_manager.mv.db");
        } else {
            java.net.URL resource = CardDatabaseTestSupport.class.getResource(
                    "/legacy-card-database/h2-2.2.220/card_manager.mv.db");
            if (resource == null || !"file".equals(resource.getProtocol())) {
                throw new IOException("Missing genuine H2 2.2.220 card capture resource");
            }
            try {
                source = Path.of(resource.toURI());
            } catch (java.net.URISyntaxException exception) {
                throw new IOException("Invalid card capture resource", exception);
            }
        }
        if (!Files.isRegularFile(source) || Files.size(source) == 0L) {
            throw new IOException("Genuine non-empty legacy card capture is required: " + source);
        }
        Path destination = destinationDirectory.resolve("card_manager.mv.db");
        Files.copy(source, destination);
        return destination;
    }

    static Path legacyCardManifest() throws IOException {
        String requested = System.getProperty("legacyCardCaptureDirectory");
        if (requested != null) {
            return Path.of(requested).toAbsolutePath().normalize().resolve("capture.properties");
        }
        java.net.URL resource = CardDatabaseTestSupport.class.getResource(
                "/legacy-card-database/h2-2.2.220/capture.properties");
        if (resource == null || !"file".equals(resource.getProtocol())) {
            throw new IOException("Missing genuine card capture manifest");
        }
        try {
            return Path.of(resource.toURI());
        } catch (java.net.URISyntaxException exception) {
            throw new IOException("Invalid card capture manifest", exception);
        }
    }

    static DataBaseCardStorage<Object> open(Path databaseDirectory, String puName,
            String ddlMode) throws IOException, DBException {
        Map<String, String> overrides = new HashMap<>();
        overrides.put("jakarta.persistence.jdbc.url", databaseUrl(databaseDirectory));
        if (ddlMode != null) {
            overrides.put("eclipselink.ddl-generation", ddlMode);
        }
        DataBaseCardStorage<Object> storage = new DataBaseCardStorage<>();
        storage.setPU(puName);
        storage.setDataBaseProperties(overrides);
        try {
            storage.initialize();
            return storage;
        } catch (RuntimeException exception) {
            storage.close();
            throw exception;
        }
    }

    static void importLegacyFixture(Path databaseDirectory) throws IOException, SQLException {
        if (CardDatabaseTestSupport.class.getResource(FIXTURE_RESOURCE) == null) {
            throw new IOException("Missing legacy fixture resource " + FIXTURE_RESOURCE);
        }
        String url = databaseUrl(databaseDirectory);
        try (Connection connection = java.sql.DriverManager.getConnection(url, USER, PASSWORD);
                Reader script = new InputStreamReader(
                        CardDatabaseTestSupport.class.getResourceAsStream(FIXTURE_RESOURCE),
                        StandardCharsets.UTF_8)) {
            RunScript.execute(connection, script);
        }
    }

    static Connection connectTest(Path databaseDirectory) throws IOException, SQLException {
        return java.sql.DriverManager.getConnection(databaseUrl(databaseDirectory), USER, "tester");
    }

    static Connection connect(Path databaseDirectory) throws IOException, SQLException {
        return java.sql.DriverManager.getConnection(databaseUrl(databaseDirectory), USER, PASSWORD);
    }

    /** Seed one complete synthetic object graph using the generated JPA controllers. */
    static void seedLegacyFixture(DataBaseCardStorage<Object> storage) throws Exception {
        EntityManagerFactory emf = storage.getEntityManagerFactory();
        Game game = new Game("Legacy Game");
        new GameJpaController(emf).create(game);

        CardType cardType = new CardType("legacy-type");
        new CardTypeJpaController(emf).create(cardType);

        CardSet cardSet = new CardSet(new CardSetPK(game.getId()),
                "LEGACY", "Legacy Set", new Date(0L));
        cardSet.setGame(game);
        new CardSetJpaController(emf).create(cardSet);

        Card card = new Card(new CardPK(cardType.getId()), "Legacy Card",
                new byte[]{0, 1, 2, 127, -128, -1, 0});
        card.setId("LEGACY-EXT-1");
        card.setCardType(cardType);
        new CardJpaController(emf).create(card);
        if (card.getCardPK().getId() <= 0) {
            throw new IllegalStateException("EclipseLink did not generate a positive CardPK.id");
        }

        cardSet = new CardSetJpaController(emf).findCardSet(cardSet.getCardSetPK());
        cardSet.setCardList(new ArrayList<>());
        cardSet.getCardList().add(card);
        new CardSetJpaController(emf).edit(cardSet);

        CardAttribute attribute = new CardAttribute("legacy-attribute");
        new CardAttributeJpaController(emf).create(attribute);
        CardHasCardAttribute cardAttribute = new CardHasCardAttribute(
                card.getCardPK().getId(), card.getCardPK().getCardTypeId(), attribute.getId());
        cardAttribute.setValue("legacy-value");
        cardAttribute.setCard(card);
        cardAttribute.setCardAttribute(attribute);
        new CardHasCardAttributeJpaController(emf).create(cardAttribute);

        CardCollectionType collectionType = new CardCollectionType("legacy-collection-type");
        new CardCollectionTypeJpaController(emf).create(collectionType);
        CardCollection collection = new CardCollection(collectionType.getId(), "Legacy Collection");
        collection.setCardCollectionType(collectionType);
        new CardCollectionJpaController(emf).create(collection);
        CardCollectionHasCard collectionCard = new CardCollectionHasCard(
                collection.getCardCollectionPK().getId(),
                collection.getCardCollectionPK().getCardCollectionTypeId(),
                card.getCardPK().getId(), card.getCardPK().getCardTypeId(), 3);
        collectionCard.setCardCollection(collection);
        collectionCard.setCard(card);
        new CardCollectionHasCardJpaController(emf).create(collectionCard);
    }

    /** Semantic schema shape, excluding H2-generated constraint and catalog names. */
    static Map<String, List<ColumnSnapshot>> schemaSnapshot(Connection connection)
            throws SQLException {
        return schemaSnapshot(connection, MAPPED_TABLES);
    }

    private static Map<String, List<ColumnSnapshot>> schemaSnapshot(Connection connection,
            List<String> tables) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        Map<String, List<ColumnSnapshot>> snapshots = new LinkedHashMap<>();
        Map<String, ColumnSnapshotBuilder> columns = new LinkedHashMap<>();
        for (String table : tables) {
            List<ColumnSnapshotBuilder> tableColumns = new ArrayList<>();
            try (ResultSet result = metadata.getColumns(null, "PUBLIC", table.toUpperCase(Locale.ROOT), null)) {
                while (result.next()) {
                    ColumnSnapshotBuilder column = new ColumnSnapshotBuilder(
                            result.getString("COLUMN_NAME").toLowerCase(Locale.ROOT),
                            result.getInt("ORDINAL_POSITION"), result.getInt("DATA_TYPE"),
                            result.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls,
                            result.getInt("COLUMN_SIZE"));
                    tableColumns.add(column);
                    columns.put(key(table, column.name), column);
                }
            }
            tableColumns.sort((left, right) -> Integer.compare(left.order, right.order));
            List<ColumnSnapshot> snapshot = new ArrayList<>();
            snapshots.put(table, snapshot);
            for (ColumnSnapshotBuilder ignored : tableColumns) {
                snapshot.add(null);
            }
            try (ResultSet keys = metadata.getPrimaryKeys(null, "PUBLIC", table.toUpperCase(Locale.ROOT))) {
                while (keys.next()) {
                    ColumnSnapshotBuilder column = columns.get(key(table,
                            keys.getString("COLUMN_NAME").toLowerCase(Locale.ROOT)));
                    column.keyType = "PRIMARY";
                }
            }
            for (ColumnSnapshotBuilder column : tableColumns) {
                snapshot.set(column.order - 1, column.snapshot());
            }
        }
        for (String table : tables) {
            try (ResultSet keys = metadata.getImportedKeys(null, "PUBLIC", table.toUpperCase(Locale.ROOT))) {
                while (keys.next()) {
                    String columnName = keys.getString("FKCOLUMN_NAME").toLowerCase(Locale.ROOT);
                    ColumnSnapshotBuilder column = columns.get(key(table, columnName));
                    column.keyType = "PRIMARY".equals(column.keyType)
                            ? "PRIMARY+FOREIGN" : "FOREIGN";
                    column.referencedTable = keys.getString("PKTABLE_NAME").toLowerCase(Locale.ROOT);
                    column.referencedColumn = keys.getString("PKCOLUMN_NAME").toLowerCase(Locale.ROOT);
                    List<ColumnSnapshot> tableSnapshot = snapshots.get(table);
                    tableSnapshot.set(column.order - 1, column.snapshot());
                }
            }
        }
        return snapshots;
    }

    /** Stable row values ordered by each table's actual primary key. */
    static Map<String, List<List<String>>> dataSnapshot(Connection connection)
            throws SQLException {
        List<String> tables = publicTableNames(connection.getMetaData());
        Map<String, List<List<String>>> snapshot = new LinkedHashMap<>();
        DatabaseMetaData metadata = connection.getMetaData();
        for (String table : tables) {
            String upperTable = table.toUpperCase(Locale.ROOT);
            List<String> primaryKeys = new ArrayList<>();
            try (ResultSet keys = metadata.getPrimaryKeys(null, "PUBLIC", upperTable)) {
                String[] orderedKeys = new String[64];
                while (keys.next()) {
                    int sequence = keys.getShort("KEY_SEQ");
                    if (sequence >= orderedKeys.length) {
                        orderedKeys = java.util.Arrays.copyOf(orderedKeys, sequence + 1);
                    }
                    orderedKeys[sequence - 1] = keys.getString("COLUMN_NAME");
                }
                for (String key : orderedKeys) {
                    if (key != null) {
                        primaryKeys.add(key);
                    }
                }
            }
            StringBuilder sql = new StringBuilder("SELECT * FROM \"").append(upperTable).append('"');
            if (!primaryKeys.isEmpty()) {
                sql.append(" ORDER BY ");
                for (int index = 0; index < primaryKeys.size(); index++) {
                    if (index > 0) {
                        sql.append(", ");
                    }
                    sql.append('"').append(primaryKeys.get(index)).append('"');
                }
            }
            List<List<String>> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(sql.toString());
                    ResultSet result = statement.executeQuery()) {
                int columnCount = result.getMetaData().getColumnCount();
                while (result.next()) {
                    List<String> row = new ArrayList<>();
                    for (int index = 1; index <= columnCount; index++) {
                        row.add(canonicalValue(result.getObject(index)));
                    }
                    rows.add(row);
                }
            }
            snapshot.put(table, rows);
        }
        return snapshot;
    }

    /** Complete PUBLIC schema, including secondary index/uniqueness semantics. */
    static List<String> completeSchemaSignature(Connection connection) throws SQLException {
        List<String> tables = publicTableNames(connection.getMetaData());
        List<String> signature = new ArrayList<>(schemaSignature(schemaSnapshot(connection, tables)));
        signature.addAll(indexSignature(connection, tables));
        return signature;
    }

    private static List<String> publicTableNames(DatabaseMetaData metadata) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (ResultSet result = metadata.getTables(null, "PUBLIC", null, null)) {
            while (result.next()) {
                String type = result.getString("TABLE_TYPE");
                if ("BASE TABLE".equals(type) || "TABLE".equals(type)) {
                    tables.add(result.getString("TABLE_NAME").toLowerCase(Locale.ROOT));
                }
            }
        }
        java.util.Collections.sort(tables);
        return tables;
    }

    private static List<String> indexSignature(Connection connection, List<String> tables)
            throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        List<String> indexes = new ArrayList<>();
        for (String table : tables) {
            try (ResultSet result = metadata.getIndexInfo(null, "PUBLIC",
                    table.toUpperCase(Locale.ROOT), false, false)) {
                while (result.next()) {
                    String column = result.getString("COLUMN_NAME");
                    if (column == null) {
                        continue;
                    }
                    indexes.add("INDEX:" + table + ":" + column.toLowerCase(Locale.ROOT)
                            + ":nonUnique=" + result.getBoolean("NON_UNIQUE")
                            + ":position=" + result.getShort("ORDINAL_POSITION")
                            + ":order=" + result.getString("ASC_OR_DESC")
                            + ":type=" + result.getShort("TYPE"));
                }
            }
        }
        java.util.Collections.sort(indexes);
        return indexes;
    }

    static List<String> schemaSignature(Map<String, List<ColumnSnapshot>> snapshot) {
        List<String> signature = new ArrayList<>();
        for (Map.Entry<String, List<ColumnSnapshot>> table : snapshot.entrySet()) {
            for (ColumnSnapshot column : table.getValue()) {
                signature.add(table.getKey() + "." + column.name() + ":"
                        + column.jdbcType() + ":" + column.nullable() + ":" + column.size()
                        + ":" + column.keyType() + ":" + column.referencedTable()
                        + "." + column.referencedColumn());
            }
        }
        return signature;
    }

    private static String canonicalValue(Object value) throws SQLException {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[]) {
            return "bytes:" + Base64.getEncoder().encodeToString((byte[]) value);
        }
        if (value instanceof Blob) {
            Blob blob = (Blob) value;
            try {
                return "bytes:" + Base64.getEncoder().encodeToString(
                        blob.getBytes(1L, (int) blob.length()));
            } finally {
                blob.free();
            }
        }
        if (value instanceof Clob) {
            Clob clob = (Clob) value;
            try {
                return "text:" + clob.getSubString(1L, (int) clob.length());
            } finally {
                clob.free();
            }
        }
        if (value instanceof Timestamp) {
            return "timestamp:" + ((Timestamp) value).toLocalDateTime().toString();
        }
        return value.getClass().getName() + ":" + value.toString();
    }

    private static String key(String table, String column) {
        return table + "." + column;
    }

    private static final class ColumnSnapshotBuilder {
        private final String name;
        private final int order;
        private final int jdbcType;
        private final boolean nullable;
        private final int size;
        private String keyType = "NONE";
        private String referencedTable;
        private String referencedColumn;

        private ColumnSnapshotBuilder(String name, int order, int jdbcType,
                boolean nullable, int size) {
            this.name = name;
            this.order = order;
            this.jdbcType = jdbcType;
            this.nullable = nullable;
            this.size = size;
        }

        private ColumnSnapshot snapshot() {
            return new ColumnSnapshot(name, jdbcType, nullable, size, keyType,
                    referencedTable, referencedColumn);
        }
    }

    static final class ColumnSnapshot {
        private final String name;
        private final int jdbcType;
        private final boolean nullable;
        private final int size;
        private final String keyType;
        private final String referencedTable;
        private final String referencedColumn;

        private ColumnSnapshot(String name, int jdbcType, boolean nullable, int size,
                String keyType, String referencedTable, String referencedColumn) {
            this.name = name;
            this.jdbcType = jdbcType;
            this.nullable = nullable;
            this.size = size;
            this.keyType = keyType;
            this.referencedTable = referencedTable;
            this.referencedColumn = referencedColumn;
        }

        String name() {
            return name;
        }

        int jdbcType() {
            return jdbcType;
        }

        boolean nullable() {
            return nullable;
        }

        int size() {
            return size;
        }

        String keyType() {
            return keyType;
        }

        String referencedTable() {
            return referencedTable;
        }

        String referencedColumn() {
            return referencedColumn;
        }
    }
}
