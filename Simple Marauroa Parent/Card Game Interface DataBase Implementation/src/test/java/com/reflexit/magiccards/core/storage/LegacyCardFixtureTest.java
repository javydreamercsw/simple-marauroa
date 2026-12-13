package com.reflexit.magiccards.core.storage;

import static com.reflexit.magiccards.core.storage.CardDatabaseTestSupport.ColumnSnapshot;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDateTime;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LegacyCardFixtureTest {

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void importsLegacySchemaAndData() throws Exception {
        assertNotNull("The genuine legacy SQL fixture must be packaged",
                getClass().getResource(CardDatabaseTestSupport.FIXTURE_RESOURCE));
        Path databaseDirectory = temporaryFolder.newFolder("legacy-reimport").toPath();
        CardDatabaseTestSupport.importLegacyFixture(databaseDirectory);

        try (Connection connection = CardDatabaseTestSupport.connect(databaseDirectory)) {
            Object[] card = row(connection,
                    "SELECT c.name, c.text, c.id, c.card_type_id, c.\"CARDID\", ct.name "
                    + "FROM card c JOIN card_type ct ON ct.id = c.card_type_id");
            assertEquals("Legacy Card", card[0]);
            assertArrayEquals(new byte[]{0, 1, 2, 127, -128, -1, 0}, (byte[]) card[1]);
            int cardId = ((Number) card[2]).intValue();
            int cardTypeId = ((Number) card[3]).intValue();
            assertEquals("Single allocation must generate CardPK.id 1", 1, cardId);
            assertEquals("Single allocation must generate CardPK.cardTypeId 1", 1, cardTypeId);
            assertEquals("LEGACY-EXT-1", card[4]);
            assertEquals("legacy-type", card[5]);

            Object[] generator = row(connection,
                    "SELECT last_id FROM card_id WHERE tablename = 'card'");
            assertEquals(1, ((Number) generator[0]).intValue());
            Object[] allGenerators = row(connection,
                    "SELECT count(*), min(last_id), max(last_id) FROM card_id");
            assertEquals(7, ((Number) allGenerators[0]).intValue());
            assertEquals(1, ((Number) allGenerators[1]).intValue());
            assertEquals(1, ((Number) allGenerators[2]).intValue());

            assertEquals(1, count(connection, "SELECT count(*) FROM game WHERE name = 'Legacy Game'"));
            assertEquals(1, count(connection, "SELECT count(*) FROM card_type WHERE name = 'legacy-type'"));
            assertEquals(1, count(connection, "SELECT count(*) FROM card_attribute WHERE name = 'legacy-attribute'"));
            assertEquals(1, count(connection,
                    "SELECT count(*) FROM card_collection_type WHERE name = 'legacy-collection-type'"));
            Object[] cardSet = row(connection,
                    "SELECT s.id, s.game_id, s.released, g.id, g.name FROM card_set s "
                    + "JOIN game g ON g.id = s.game_id WHERE s.name = 'Legacy Set'");
            int cardSetId = ((Number) cardSet[0]).intValue();
            int gameId = ((Number) cardSet[1]).intValue();
            assertEquals(1, cardSetId);
            assertEquals(1, gameId);
            assertEquals(gameId, ((Number) cardSet[3]).intValue());
            assertEquals("Legacy Game", cardSet[4]);
            assertEquals(LocalDateTime.of(1969, 12, 31, 18, 0),
                    ((Timestamp) cardSet[2]).toLocalDateTime());

            Object[] setJoin = row(connection,
                    "SELECT card_id, card_card_type_id, card_set_id, card_set_game_id, c.name, s.name "
                    + "FROM card_set_has_card h "
                    + "JOIN card c ON c.id = h.card_id AND c.card_type_id = h.card_card_type_id "
                    + "JOIN card_set s ON s.id = h.card_set_id AND s.game_id = h.card_set_game_id");
            assertEquals(cardId, ((Number) setJoin[0]).intValue());
            assertEquals(cardTypeId, ((Number) setJoin[1]).intValue());
            assertEquals(cardSetId, ((Number) setJoin[2]).intValue());
            assertEquals(gameId, ((Number) setJoin[3]).intValue());
            assertEquals("Legacy Card", setJoin[4]);
            assertEquals("Legacy Set", setJoin[5]);

            Object[] attributeJoin = row(connection,
                    "SELECT h.card_id, h.card_card_type_id, a.name, h.\"VALUE\", a.id "
                    + "FROM card_has_card_attribute h JOIN card_attribute a "
                    + "ON a.id = h.card_attribute_id WHERE h.card_attribute_id = a.id");
            assertEquals(cardId, ((Number) attributeJoin[0]).intValue());
            assertEquals(cardTypeId, ((Number) attributeJoin[1]).intValue());
            assertEquals("legacy-attribute", attributeJoin[2]);
            assertEquals("legacy-value", attributeJoin[3]);
            assertEquals(1, ((Number) attributeJoin[4]).intValue());

            Object[] collectionJoin = row(connection,
                    "SELECT cc.name, h.amount, h.card_id, h.card_card_type_id, "
                    + "cct.name, cct.id, cc.id "
                    + "FROM card_collection_has_card h JOIN card_collection cc "
                    + "ON cc.id = h.card_collection_id "
                    + "AND cc.card_collection_type_id = h.card_collection_card_collection_type_id "
                    + "JOIN card_collection_type cct ON cct.id = cc.card_collection_type_id");
            assertEquals("Legacy Collection", collectionJoin[0]);
            assertEquals(3, ((Number) collectionJoin[1]).intValue());
            assertEquals(cardId, ((Number) collectionJoin[2]).intValue());
            assertEquals(cardTypeId, ((Number) collectionJoin[3]).intValue());
            assertEquals("legacy-collection-type", collectionJoin[4]);
            assertEquals(1, ((Number) collectionJoin[5]).intValue());
            assertEquals(1, ((Number) collectionJoin[6]).intValue());

            Map<String, List<ColumnSnapshot>> schema =
                    CardDatabaseTestSupport.schemaSnapshot(connection);
            assertEquals(CardDatabaseTestSupport.MAPPED_TABLES.size(), schema.size());
            for (String table : CardDatabaseTestSupport.MAPPED_TABLES) {
                assertFalse("Expected mapped columns for " + table, schema.get(table).isEmpty());
            }
            assertCompositeCardForeignKey(schema, "card_set_has_card");
            assertCompositeCardForeignKey(schema, "card_has_card_attribute");
            assertCompositeCardForeignKey(schema, "card_collection_has_card");
            assertForeignKey(schema, "card_set_has_card", "card_set_id", "card_set", "id");
            assertForeignKey(schema, "card_set_has_card", "card_set_game_id", "card_set", "game_id");
            assertForeignKey(schema, "card_collection_has_card", "card_collection_id",
                    "card_collection", "id");
            assertForeignKey(schema, "card_collection_has_card", "card_collection_card_collection_type_id",
                    "card_collection", "card_collection_type_id");
            assertForeignKey(schema, "card", "card_type_id", "card_type", "id");
            assertForeignKey(schema, "card_set", "game_id", "game", "id");
            assertForeignKey(schema, "card_collection", "card_collection_type_id",
                    "card_collection_type", "id");
            assertForeignKey(schema, "card_has_card_attribute", "card_attribute_id",
                    "card_attribute", "id");
            assertPrimaryKey(schema, "card_has_card_attribute", "card_attribute_id");
            assertPrimaryKey(schema, "card_set_has_card", "card_set_id");
            assertPrimaryKey(schema, "card_set_has_card", "card_set_game_id");
            assertPrimaryKey(schema, "card_collection_has_card", "card_collection_id");
            assertPrimaryKey(schema, "card_collection_has_card", "card_collection_card_collection_type_id");
            assertPrimaryKey(schema, "card", "id");
            assertPrimaryKey(schema, "card", "card_type_id");
            assertPrimaryKey(schema, "card_set", "id");
            assertPrimaryKey(schema, "card_set", "game_id");
            assertPrimaryKey(schema, "card_collection", "id");
            assertPrimaryKey(schema, "card_collection", "card_collection_type_id");
            assertPrimaryKey(schema, "card_id", "tablename");
        }
    }

    private static void assertCompositeCardForeignKey(
            Map<String, List<ColumnSnapshot>> schema, String table) {
        assertForeignKey(schema, table, "card_id", "card", "id");
        assertForeignKey(schema, table, "card_card_type_id", "card", "card_type_id");
        assertPrimaryKey(schema, table, "card_id");
        assertPrimaryKey(schema, table, "card_card_type_id");
    }

    private static void assertForeignKey(Map<String, List<ColumnSnapshot>> schema,
            String table, String column, String referencedTable, String referencedColumn) {
        ColumnSnapshot snapshot = column(schema, table, column);
        assertTrue(table + "." + column + " key type was " + snapshot.keyType(),
                snapshot.keyType().contains("FOREIGN"));
        assertEquals(referencedTable, snapshot.referencedTable());
        assertEquals(referencedColumn, snapshot.referencedColumn());
    }

    private static void assertPrimaryKey(Map<String, List<ColumnSnapshot>> schema,
            String table, String column) {
        assertTrue(table + "." + column + " must participate in its primary key",
                column(schema, table, column).keyType().contains("PRIMARY"));
    }

    private static ColumnSnapshot column(Map<String, List<ColumnSnapshot>> schema,
            String table, String column) {
        return schema.get(table).stream().filter(candidate -> candidate.name().equals(column))
                .findFirst().orElseThrow(() -> new AssertionError("Missing " + table + "." + column));
    }

    private static Object[] row(Connection connection, String sql) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            assertTrue("Expected one row for: " + sql, result.next());
            Object[] values = new Object[result.getMetaData().getColumnCount()];
            for (int index = 0; index < values.length; index++) {
                values[index] = result.getObject(index + 1);
            }
            assertFalse("Expected exactly one row for: " + sql, result.next());
            return values;
        }
    }

    private static int count(Connection connection, String sql) throws Exception {
        return ((Number) row(connection, sql)[0]).intValue();
    }
}
