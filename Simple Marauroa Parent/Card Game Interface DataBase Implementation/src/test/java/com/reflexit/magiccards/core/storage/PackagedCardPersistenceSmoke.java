package com.reflexit.magiccards.core.storage;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** JDK-only harness that tests the packaged entity graph through public Jakarta JPA. */
public final class PackagedCardPersistenceSmoke {

    private PackagedCardPersistenceSmoke() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException(
                    "Expected exactly: <built-card-jar> <Maven-runtime-classpath>");
        }
        Path cardJar = Paths.get(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(cardJar) || !cardJar.getFileName().toString().endsWith(".jar")) {
            throw new IllegalArgumentException("Not an actual card JAR: " + cardJar);
        }
        if (args[1].isEmpty()) {
            throw new IllegalArgumentException("Maven runtime classpath must not be empty");
        }
        List<URL> urls = new ArrayList<>();
        urls.add(cardJar.toUri().toURL());
        String[] entries = args[1].split(java.util.regex.Pattern.quote(
                java.io.File.pathSeparator));
        for (String entry : entries) {
            if (entry.isEmpty()) {
                throw new IllegalArgumentException("Classpath contains an empty entry");
            }
            Path dependency = Paths.get(entry).toAbsolutePath().normalize();
            if (!Files.exists(dependency)) {
                throw new IllegalArgumentException("Classpath entry does not exist: " + dependency);
            }
            urls.add(dependency.toUri().toURL());
        }

        Path scratch = Files.createTempDirectory("card-persistence-smoke-");
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
                ClassLoader.getPlatformClassLoader())) {
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            try {
                Thread.currentThread().setContextClassLoader(loader);
                runSmoke(loader, scratch, cardJar);
            } finally {
                Thread.currentThread().setContextClassLoader(previous);
            }
        } finally {
            deleteScratch(scratch);
        }
        System.out.println("Packaged Jakarta persistence smoke passed for " + cardJar);
    }

    private static void runSmoke(ClassLoader loader, Path scratch, Path cardJar) throws Exception {
        List<URL> descriptors = new ArrayList<>();
        java.util.Enumeration<URL> discovered = loader.getResources("META-INF/persistence.xml");
        while (discovered.hasMoreElements()) {
            descriptors.add(discovered.nextElement());
        }
        if (descriptors.size() != 1) {
            throw new AssertionError("Expected exactly one packaged persistence descriptor, got "
                    + descriptors);
        }
        URL descriptor = descriptors.get(0);
        if (!"jar".equals(descriptor.getProtocol())) {
            throw new AssertionError("Expected jar descriptor URL, got " + descriptor);
        }
        java.net.JarURLConnection jarConnection = (java.net.JarURLConnection) descriptor.openConnection();
        jarConnection.setUseCaches(false);
        try (java.util.jar.JarFile ignored = jarConnection.getJarFile()) {
            Path descriptorJar = Paths.get(jarConnection.getJarFileURL().toURI())
                    .toAbsolutePath().normalize();
            if (!cardJar.equals(descriptorJar)) {
                throw new AssertionError("Descriptor must come from the provided card JAR "
                        + cardJar + ", not " + descriptorJar);
            }
        }

        Class<?> persistence = loader.loadClass("jakarta.persistence.Persistence");
        Class<?> factoryApi = loader.loadClass("jakarta.persistence.EntityManagerFactory");
        Class<?> managerApi = loader.loadClass("jakarta.persistence.EntityManager");
        Class<?> transactionApi = loader.loadClass("jakarta.persistence.EntityTransaction");
        Class<?> queryApi = loader.loadClass("jakarta.persistence.Query");
        Map<String, String> properties = new HashMap<>();
        properties.put("jakarta.persistence.jdbc.url",
                "jdbc:h2:file:" + scratch.resolve("card_manager").toAbsolutePath()
                + ";NON_KEYWORDS=VALUE");
        properties.put("eclipselink.ddl-generation", "drop-and-create-tables");

        Object factory = null;
        Object manager = null;
        Object transaction = null;
        try {
            factory = invoke(persistence, null, "createEntityManagerFactory",
                    new Class<?>[]{String.class, Map.class},
                    "Card_Game_Interface_TestPU", properties);
            manager = invoke(factoryApi, factory, "createEntityManager", new Class<?>[0]);
            transaction = invoke(managerApi, manager, "getTransaction", new Class<?>[0]);
            invoke(transactionApi, transaction, "begin", new Class<?>[0]);
            Class<?> cardType = loader.loadClass(
                    "com.reflexit.magiccards.core.storage.database.CardType");
            Object entity = cardType.getConstructor(String.class).newInstance("packaged-smoke-type");
            invoke(managerApi, manager, "persist", new Class<?>[]{Object.class}, entity);
            invoke(transactionApi, transaction, "commit", new Class<?>[0]);
            Number id = (Number) cardType.getMethod("getId").invoke(entity);
            if (id.intValue() <= 0) {
                throw new AssertionError("Generated CardType ID was not positive: " + id);
            }
            Object query = invoke(managerApi, manager, "createNamedQuery",
                    new Class<?>[]{String.class}, "CardType.findAll");
            List<?> results = (List<?>) invoke(queryApi, query, "getResultList", new Class<?>[0]);
            if (results.size() != 1 || !cardType.isInstance(results.get(0))) {
                throw new AssertionError("CardType.findAll did not return the committed entity");
            }
            Number queriedId = (Number) cardType.getMethod("getId").invoke(results.get(0));
            if (!id.equals(queriedId)) {
                throw new AssertionError("Queried generated ID differs: " + queriedId + " vs " + id);
            }
            if (entity.getClass().getClassLoader() != loader
                    || results.get(0).getClass().getClassLoader() != loader) {
                throw new AssertionError("Entity metadata/classes did not come from isolated loader");
            }
        } finally {
            if (transaction != null && (Boolean) invoke(transactionApi, transaction,
                    "isActive", new Class<?>[0])) {
                invoke(transactionApi, transaction, "rollback", new Class<?>[0]);
            }
            if (manager != null) {
                invoke(managerApi, manager, "close", new Class<?>[0]);
            }
            if (factory != null) {
                invoke(factoryApi, factory, "close", new Class<?>[0]);
            }
        }
    }

    private static Object invoke(Class<?> api, Object target, String name,
            Class<?>[] parameterTypes, Object... arguments) throws Exception {
        Method method = api.getMethod(name, parameterTypes);
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException invocationFailure) {
            Throwable cause = invocationFailure.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw invocationFailure;
        }
    }

    private static void deleteScratch(Path scratch) throws IOException {
        if (!Files.exists(scratch) || !scratch.getFileName().toString()
                .startsWith("card-persistence-smoke-")) {
            return;
        }
        try (Stream<Path> paths = Files.walk(scratch)) {
            Path[] files = paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        }
    }
}
