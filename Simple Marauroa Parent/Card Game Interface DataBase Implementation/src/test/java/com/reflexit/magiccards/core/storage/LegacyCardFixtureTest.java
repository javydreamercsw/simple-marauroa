package com.reflexit.magiccards.core.storage;

import static com.reflexit.magiccards.core.storage.CardDatabaseTestSupport.ColumnSnapshot;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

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
            Object[] card = row(connection, "SELECT name, text, id, card_type_id, \"CARDID\" FROM card");
            assertEquals("Legacy Card", card[0]);
            assertArrayEquals(new byte[]{0, 1, 2, 127, -128, -1, 0}, (byte[]) card[1]);
            int cardId = ((Number) card[2]).intValue();
            int cardTypeId = ((Number) card[3]).intValue();
            assertTrue("Generated CardPK.id must be positive", cardId > 0);
            assertTrue("CardPK.cardTypeId must be positive", cardTypeId > 0);
            assertEquals("LEGACY-EXT-1", card[4]);

            Object[] generator = row(connection,
                    "SELECT last_id FROM card_id WHERE tablename = 'card'");
            assertTrue(((Number) generator[0]).intValue() > 0);

            assertEquals(1, count(connection, "SELECT count(*) FROM game WHERE name = 'Legacy Game'"));
            assertEquals(1, count(connection, "SELECT count(*) FROM card_type WHERE name = 'legacy-type'"));
            assertEquals(1, count(connection, "SELECT count(*) FROM card_attribute WHERE name = 'legacy-attribute'"));
            assertEquals(1, count(connection,
                    "SELECT count(*) FROM card_collection_type WHERE name = 'legacy-collection-type'"));
            Object[] cardSet = row(connection,
                    "SELECT id, game_id, released FROM card_set WHERE name = 'Legacy Set'");
            int cardSetId = ((Number) cardSet[0]).intValue();
            int gameId = ((Number) cardSet[1]).intValue();
            assertTrue(cardSetId > 0);
            assertTrue(gameId > 0);
            assertEquals(new Timestamp(0L), cardSet[2]);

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
                    "SELECT h.card_id, h.card_card_type_id, a.name, h.\"VALUE\""
                    + "FROM card_has_card_attribute h JOIN card_attribute a "
                    + "ON a.id = h.card_attribute_id WHERE h.card_attribute_id = a.id");
            assertEquals(cardId, ((Number) attributeJoin[0]).intValue());
            assertEquals(cardTypeId, ((Number) attributeJoin[1]).intValue());
            assertEquals("legacy-attribute", attributeJoin[2]);
            assertEquals("legacy-value", attributeJoin[3]);

            Object[] collectionJoin = row(connection,
                    "SELECT cc.name, h.amount, h.card_id, h.card_card_type_id "
                    + "FROM card_collection_has_card h JOIN card_collection cc "
                    + "ON cc.id = h.card_collection_id "
                    + "AND cc.card_collection_type_id = h.card_collection_card_collection_type_id");
            assertEquals("Legacy Collection", collectionJoin[0]);
            assertEquals(3, ((Number) collectionJoin[1]).intValue());
            assertEquals(cardId, ((Number) collectionJoin[2]).intValue());
            assertEquals(cardTypeId, ((Number) collectionJoin[3]).intValue());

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
            assertPrimaryKey(schema, "card_has_card_attribute", "card_attribute_id");
            assertPrimaryKey(schema, "card_collection_has_card", "card_collection_id");
            assertPrimaryKey(schema, "card_set_has_card", "card_set_id");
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
