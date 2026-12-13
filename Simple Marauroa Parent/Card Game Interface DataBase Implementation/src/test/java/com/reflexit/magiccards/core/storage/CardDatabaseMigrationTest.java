package com.reflexit.magiccards.core.storage;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.reflexit.magiccards.core.storage.database.Card;
import com.reflexit.magiccards.core.storage.database.CardCollection;
import com.reflexit.magiccards.core.storage.database.CardCollectionHasCard;
import com.reflexit.magiccards.core.storage.database.CardHasCardAttribute;
import com.reflexit.magiccards.core.storage.database.CardPK;
import com.reflexit.magiccards.core.storage.database.CardSet;
import com.reflexit.magiccards.core.storage.database.CardType;
import com.reflexit.magiccards.core.storage.database.controller.CardJpaController;
import com.reflexit.magiccards.core.storage.database.controller.CardTypeJpaController;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Real provider behavior on isolated H2 databases, before and after migration. */
public class CardDatabaseMigrationTest {

    private static final String TEST_PU = "Card_Game_Interface_TestPU";
    private static final String MAIN_PU = "Card_Game_InterfacePU";
    private static final byte[] TEXT = {0, 1, 2, 127, -128, -1, 0};

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void freshProviderRoundTripsCardLobAndSequentialIds() throws Exception {
        Path database = temporaryFolder.newFolder("fresh-roundtrip").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        String firstName = "O'Brien Æther";
        String secondName = "Second 雪";
        try {
            EntityManagerFactory firstFactory = storage.getEntityManagerFactory();
            CardType type = new CardType("roundtrip-type");
            new CardTypeJpaController(firstFactory).create(type);
            Card first = createCard(firstFactory, type, firstName, "EXT-UNICODE-1", TEXT);
            Card second = createCard(firstFactory, type, secondName, "EXT-UNICODE-2", TEXT);
            CardPK firstId = first.getCardPK();
            CardPK secondId = second.getCardPK();
            assertEquals(1, firstId.getId());
            assertEquals(2, secondId.getId());
            assertTrue(firstId.getId() > 0 && secondId.getId() > 0);
            assertEquals(type.getId().intValue(), firstId.getCardTypeId());
            assertEquals(type.getId().intValue(), secondId.getCardTypeId());
            assertEquals(2, generatorValue(database, "last_id", "card"));

            Map<String, Object> parameter = Collections.<String, Object>singletonMap("name", firstName);
            assertEquals(1, storage.namedQuery("Card.findByName", parameter).size());
            assertEquals(1, storage.createdQuery(
                    "SELECT c FROM Card c WHERE c.name = :name", parameter).size());

            EntityManager reader = firstFactory.createEntityManager();
            try {
                assertCard(reader.find(Card.class, newCardPK(firstId)), firstName, TEXT);
                assertCard(reader.find(Card.class, newCardPK(secondId)), secondName, TEXT);
            } finally {
                reader.close();
            }
            storage.close();
            assertFalse(firstFactory.isOpen());

            storage = CardDatabaseTestSupport.open(database, TEST_PU, "none");
            EntityManagerFactory secondFactory = storage.getEntityManagerFactory();
            assertNotSame(firstFactory, secondFactory);
            Card third = createCard(secondFactory, type, "After factory reopen",
                    "EXT-AFTER-REOPEN", TEXT);
            assertEquals("Cross-factory allocation must advance the existing card row by one",
                    3, third.getCardPK().getId());
            assertEquals(type.getId().intValue(), third.getCardPK().getCardTypeId());
            assertEquals(3, generatorValue(database, "last_id", "card"));
            assertEquals(1, count(database,
                    "SELECT count(*) FROM card_id WHERE tablename = 'card'"));
            EntityManager reopenedReader = secondFactory.createEntityManager();
            try {
                assertCard(reopenedReader.find(Card.class, newCardPK(firstId)), firstName, TEXT);
                assertCard(reopenedReader.find(Card.class, newCardPK(secondId)), secondName, TEXT);
                assertCard(reopenedReader.find(Card.class, newCardPK(third.getCardPK())),
                        "After factory reopen", TEXT);
            } finally {
                reopenedReader.close();
            }
        } finally {
            storage.close();
        }
    }

    @Test
    public void cardSetAndCompositeAttributeRelationsSurviveReopen() throws Exception {
        Path database = temporaryFolder.newFolder("relations-reopen").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        CardDatabaseTestSupport.seedLegacyFixture(storage);
        storage.close();

        storage = CardDatabaseTestSupport.open(database, TEST_PU, "none");
        try {
            EntityManager manager = storage.getEntityManagerFactory().createEntityManager();
            try {
                assertLegacyRelationships(manager);
            } finally {
                manager.close();
            }
        } finally {
            storage.close();
        }
    }

    @Test
    public void updateAndDestroyOnlyNewlyCreatedCard() throws Exception {
        Path database = temporaryFolder.newFolder("update-new-card").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        try {
            EntityManagerFactory factory = storage.getEntityManagerFactory();
            CardDatabaseTestSupport.seedLegacyFixture(storage);
            Card original = new CardJpaController(factory).findCard(cardKey(1, 1));
            CardPK originalId = newCardPK(original.getCardPK());
            CardType newType = new CardType("update-only-type");
            new CardTypeJpaController(factory).create(newType);
            Card created = createCard(factory, newType, "Disposable", "EXT-DISPOSABLE", TEXT);
            CardPK createdId = newCardPK(created.getCardPK());
            assertFalse(originalId.equals(createdId));

            byte[] changedText = {9, 8, 0, -1};
            created.setName("Disposable edited");
            created.setId("EXT-DISPOSABLE-EDITED");
            created.setText(changedText);
            new CardJpaController(factory).edit(created);
            assertCard(new CardJpaController(factory).findCard(createdId),
                    "Disposable edited", changedText);
            assertEquals("EXT-DISPOSABLE-EDITED",
                    new CardJpaController(factory).findCard(createdId).getId());

            new CardJpaController(factory).destroy(createdId);
            assertNull(new CardJpaController(factory).findCard(createdId));
            assertCard(new CardJpaController(factory).findCard(originalId), "Legacy Card", TEXT);
            assertEquals("LEGACY-EXT-1",
                    new CardJpaController(factory).findCard(originalId).getId());
            assertEquals(1, new CardJpaController(factory).getCardCount());
        } finally {
            storage.close();
        }
    }

    @Test
    public void legacyDataReadsAndExtendsWithNoDdl() throws Exception {
        Path database = temporaryFolder.newFolder("legacy-no-ddl").toPath();
        CardDatabaseTestSupport.importLegacyFixture(database);
        Map<String, List<List<String>>> originalRows;
        try (Connection connection = CardDatabaseTestSupport.connect(database)) {
            originalRows = CardDatabaseTestSupport.dataSnapshot(connection);
        }

        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(database, MAIN_PU, "none");
        try {
            EntityManagerFactory factory = storage.getEntityManagerFactory();
            Map<String, Object> name = Collections.<String, Object>singletonMap("name", "Legacy Card");
            assertEquals(1, storage.namedQuery("Card.findByName", name).size());
            assertEquals(1, storage.createdQuery(
                    "SELECT c FROM Card c WHERE c.name = :name", name).size());
            EntityManager manager = factory.createEntityManager();
            try {
                assertLegacyRelationships(manager);
            } finally {
                manager.close();
            }

            CardType type = (CardType) storage.namedQuery("CardType.findByName",
                    Collections.<String, Object>singletonMap("name", "legacy-type")).get(0);
            int oldGenerator = mainGeneratorValue(database);
            Card added = createCard(factory, type, "Legacy Appended", "EXT-LEGACY-APPENDED",
                    new byte[]{4, 5, 6});
            assertEquals(2, added.getCardPK().getId());
            assertTrue(added.getCardPK().getId() > 0);
            assertFalse(cardKey(1, type.getId()).equals(added.getCardPK()));
            assertEquals(oldGenerator + 1, mainGeneratorValue(database));
            assertEquals(1, mainCount(database,
                    "SELECT count(*) FROM card_id WHERE tablename = 'card'"));

            Map<String, List<List<String>>> currentRows;
            try (Connection connection = CardDatabaseTestSupport.connect(database)) {
                currentRows = CardDatabaseTestSupport.dataSnapshot(connection);
            }
            for (String table : CardDatabaseTestSupport.MAPPED_TABLES) {
                if (!"card".equals(table) && !"card_id".equals(table)) {
                    assertEquals("Original rows changed in " + table,
                            originalRows.get(table), currentRows.get(table));
                }
            }
            assertEquals(originalRows.get("card").get(0), currentRows.get("card").get(0));
            assertEquals(2, currentRows.get("card").size());
            List<List<String>> expectedGenerators = new java.util.ArrayList<>();
            List<String> expectedCardGenerator = null;
            for (List<String> generator : originalRows.get("card_id")) {
                List<String> expected = new java.util.ArrayList<>(generator);
                expectedGenerators.add(expected);
                if (generator.get(0).endsWith(":card")) {
                    assertNull("Expected exactly one card generator", expectedCardGenerator);
                    expectedCardGenerator = expected;
                }
            }
            assertNotNull("Missing card generator", expectedCardGenerator);
            int lastIdSeparator = expectedCardGenerator.get(1).lastIndexOf(':');
            expectedCardGenerator.set(1, expectedCardGenerator.get(1).substring(0, lastIdSeparator + 1)
                    + (oldGenerator + 1));
            assertEquals("Only the card generator may advance",
                    expectedGenerators, currentRows.get("card_id"));
            assertCard(new CardJpaController(factory).findCard(cardKey(1, 1)), "Legacy Card", TEXT);
            EntityManager reopenedRelations = factory.createEntityManager();
            try {
                assertLegacyRelationships(reopenedRelations);
            } finally {
                reopenedRelations.close();
            }
        } finally {
            storage.close();
        }
    }

    @Test
    public void productionDdlModePreservesLegacySchemaAndRows() throws Exception {
        Path database = temporaryFolder.newFolder("legacy-production-ddl").toPath();
        CardDatabaseTestSupport.importLegacyFixture(database);
        List<String> beforeSchema;
        Map<String, List<List<String>>> beforeRows;
        try (Connection connection = CardDatabaseTestSupport.connect(database)) {
            beforeSchema = CardDatabaseTestSupport.completeSchemaSignature(connection);
            beforeRows = CardDatabaseTestSupport.dataSnapshot(connection);
        }

        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(database, MAIN_PU, null);
        storage.close();
        try (Connection connection = CardDatabaseTestSupport.connect(database)) {
            List<String> afterSchema = CardDatabaseTestSupport.completeSchemaSignature(connection);
            Map<String, List<List<String>>> afterRows = CardDatabaseTestSupport.dataSnapshot(connection);
            assertEquals("create-or-extend-tables changed semantic columns or keys",
                    beforeSchema, afterSchema);
            assertEquals("create-or-extend-tables changed genuine legacy data", beforeRows, afterRows);
        }
    }

    @Test
    public void nativeQueryCommitsWithoutChangingTheInterface() throws Exception {
        Path database = temporaryFolder.newFolder("native-query").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        try {
            storage.nativeQuery("INSERT INTO card_attribute (id, name) "
                    + "VALUES (-42, 'native-query-only')");
            assertEquals(1, count(database,
                    "SELECT count(*) FROM card_attribute WHERE id = -42 AND name = 'native-query-only'"));
            storage.nativeQuery("DELETE FROM card_attribute WHERE id = -42");
            assertEquals(0, count(database,
                    "SELECT count(*) FROM card_attribute WHERE id = -42"));
        } finally {
            storage.close();
        }
    }

    @Test
    public void secondInitializeKeepsFactoryAndExistingRecords() throws Exception {
        Path database = temporaryFolder.newFolder("repeat-initialize").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        try {
            EntityManagerFactory originalFactory = storage.getEntityManagerFactory();
            CardType type = new CardType("repeat-initialize-type");
            new CardTypeJpaController(originalFactory).create(type);
            Card original = createCard(originalFactory, type, "Survives initialize",
                    "EXT-REINITIALIZE", TEXT);
            CardPK id = newCardPK(original.getCardPK());
            assertEquals(1, new CardJpaController(originalFactory).getCardCount());

            storage.initialize();
            assertSame(originalFactory, storage.getEntityManagerFactory());
            assertTrue(originalFactory.isOpen());
            assertEquals(1, new CardJpaController(originalFactory).getCardCount());
            assertCard(new CardJpaController(originalFactory).findCard(id), "Survives initialize", TEXT);
        } finally {
            storage.close();
        }
    }

    @Test
    public void requiredCardTextCannotBeNull() throws Exception {
        Path database = temporaryFolder.newFolder("null-required-text").toPath();
        DataBaseCardStorage<Object> storage = CardDatabaseTestSupport.open(
                database, TEST_PU, "drop-and-create-tables");
        try {
            EntityManagerFactory factory = storage.getEntityManagerFactory();
            CardType type = new CardType("null-text-type");
            new CardTypeJpaController(factory).create(type);
            Card invalid = new Card(new CardPK(type.getId()), "Invalid null text", null);
            invalid.setCardType(type);
            invalid.setId("EXT-INVALID-NULL");
            EntityManager manager = factory.createEntityManager();
            EntityTransaction transaction = manager.getTransaction();
            boolean rejected = false;
            try {
                transaction.begin();
                try {
                    manager.persist(invalid);
                    manager.flush();
                    fail("JPA accepted null required card text");
                } catch (RuntimeException expected) {
                    rejected = isNotNullConstraintViolation(expected);
                }
            } finally {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
                manager.close();
            }
            assertTrue("Expected nested H2 SQLState 23502 for null required text", rejected);
            assertFalse(transaction.isActive());
            EntityManager reader = factory.createEntityManager();
            try {
                assertTrue(reader.createQuery("SELECT c FROM Card c WHERE c.name = :name")
                        .setParameter("name", "Invalid null text").getResultList().isEmpty());
            } finally {
                reader.close();
            }
        } finally {
            storage.close();
        }
    }

    private static Card createCard(EntityManagerFactory factory, CardType type,
            String name, String externalId, byte[] text) throws Exception {
        Card card = new Card(new CardPK(type.getId()), name, text);
        card.setCardType(type);
        card.setId(externalId);
        new CardJpaController(factory).create(card);
        return card;
    }

    private static boolean isNotNullConstraintViolation(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException
                    && "23502".equals(((java.sql.SQLException) cause).getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private static void assertCard(Card card, String name, byte[] text) {
        assertNotNull(card);
        assertEquals(name, card.getName());
        assertArrayEquals(text, card.getText());
    }

    private static void assertLegacyRelationships(EntityManager manager) {
        CardPK cardId = cardKey(1, 1);
        Card card = manager.find(Card.class, cardId);
        assertCard(card, "Legacy Card", TEXT);
        assertEquals("LEGACY-EXT-1", card.getId());

        CardSet set = (CardSet) manager.createNamedQuery("CardSet.findByName")
                .setParameter("name", "Legacy Set").getSingleResult();
        assertEquals(1, set.getCardSetPK().getId());
        assertEquals(1, set.getCardSetPK().getGameId());
        assertEquals(1, set.getCardList().size());
        assertEquals(cardId, set.getCardList().get(0).getCardPK());

        List<CardHasCardAttribute> attributes = card.getCardHasCardAttributeList();
        assertEquals(1, attributes.size());
        CardHasCardAttribute attribute = attributes.get(0);
        assertEquals(1, attribute.getCardHasCardAttributePK().getCardId());
        assertEquals(1, attribute.getCardHasCardAttributePK().getCardCardTypeId());
        assertEquals(1, attribute.getCardHasCardAttributePK().getCardAttributeId());
        assertEquals("legacy-attribute", attribute.getCardAttribute().getName());
        assertEquals("legacy-value", attribute.getValue());

        CardCollection collection = (CardCollection) manager.createNamedQuery(
                "CardCollection.findByName").setParameter("name", "Legacy Collection").getSingleResult();
        assertEquals(1, collection.getCardCollectionPK().getId());
        assertEquals(1, collection.getCardCollectionPK().getCardCollectionTypeId());
        List<CardCollectionHasCard> collectionCards = collection.getCardCollectionHasCardList();
        assertEquals(1, collectionCards.size());
        CardCollectionHasCard membership = collectionCards.get(0);
        assertEquals(1, membership.getCardCollectionHasCardPK().getCardCollectionId());
        assertEquals(1, membership.getCardCollectionHasCardPK()
                .getCardCollectionCardCollectionTypeId());
        assertEquals(1, membership.getCardCollectionHasCardPK().getCardId());
        assertEquals(1, membership.getCardCollectionHasCardPK().getCardCardTypeId());
        assertEquals(cardId, membership.getCard().getCardPK());
        assertEquals(3, membership.getAmount());
    }

    private static CardPK cardKey(int id, int typeId) {
        CardPK key = new CardPK(typeId);
        key.setId(id);
        return key;
    }

    private static CardPK newCardPK(CardPK source) {
        return cardKey(source.getId(), source.getCardTypeId());
    }

    private static int mainGeneratorValue(Path database) throws Exception {
        return ((Number) mainRow(database,
                "SELECT last_id FROM card_id WHERE tablename = 'card'")[0]).intValue();
    }

    private static int mainCount(Path database, String sql) throws Exception {
        return ((Number) mainRow(database, sql)[0]).intValue();
    }

    private static Object[] mainRow(Path database, String sql) throws Exception {
        try (Connection connection = CardDatabaseTestSupport.connect(database);
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            assertTrue(result.next());
            Object[] values = new Object[result.getMetaData().getColumnCount()];
            for (int index = 0; index < values.length; index++) {
                values[index] = result.getObject(index + 1);
            }
            assertFalse(result.next());
            return values;
        }
    }

    private static int generatorValue(Path database, String column, String table) throws Exception {
        return ((Number) row(database,
                "SELECT " + column + " FROM card_id WHERE tablename = '" + table + "'")[0]).intValue();
    }

    private static int count(Path database, String sql) throws Exception {
        return ((Number) row(database, sql)[0]).intValue();
    }

    private static Object[] row(Path database, String sql) throws Exception {
        try (Connection connection = CardDatabaseTestSupport.connectTest(database);
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet result = statement.executeQuery()) {
            assertTrue(result.next());
            Object[] values = new Object[result.getMetaData().getColumnCount()];
            for (int index = 0; index < values.length; index++) {
                values[index] = result.getObject(index + 1);
            }
            assertFalse(result.next());
            return values;
        }
    }
}
