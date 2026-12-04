package com.surrealdb;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * The SurrealKV storage engine and the gRPC protocol, enabled by the crate's
 * kv-surrealkv and protocol-grpc features.
 */
public class EngineFeaturesTests {

	@Test
	@DisabledOnOs(value = OS.WINDOWS, disabledReason = "SurrealKV fails with \"Access is denied (os error 5)\" on Windows CI")
	void surrealkvPersistsAcrossConnections() throws IOException {
		// Not @TempDir: JUnit deletes that straight after the test, while the engine
		// may still be closing the store, which fails the test.
		final Path dir = Files.createTempDirectory("surrealdb-surrealkv");
		try {
			reopen("surrealkv://" + dir.resolve("db").toAbsolutePath());
		} finally {
			deleteEventually(dir);
		}
	}

	/**
	 * SurrealDB 4.0 keeps rocksdb:// as a deprecated alias of surrealkv://: on a
	 * new directory it creates a SurrealKV store. It cannot open a RocksDB
	 * directory written by driver 2.x.
	 */
	@Test
	@DisabledOnOs(value = OS.WINDOWS, disabledReason = "SurrealKV fails with \"Access is denied (os error 5)\" on Windows CI")
	void rocksdbSchemeIsAnAliasOfSurrealkv() throws IOException {
		final Path dir = Files.createTempDirectory("surrealdb-rocksdb");
		try {
			final Path db = dir.resolve("db").toAbsolutePath();
			reopen("rocksdb://" + db);
			// The directory holds a SurrealKV store, not a RocksDB one
			assertTrue(Files.exists(db.resolve("manifest")), "no SurrealKV manifest in " + db);
			assertTrue(Files.notExists(db.resolve("CURRENT")), "a RocksDB CURRENT file in " + db);
			// ...so surrealkv:// reads what rocksdb:// wrote
			try (final Surreal surreal = new Surreal()) {
				final long deadline = System.currentTimeMillis() + 10_000;
				while (true) {
					try {
						surreal.connect("surrealkv://" + db).useNs("test_ns").useDb("test_db");
						break;
					} catch (SurrealException e) {
						if (System.currentTimeMillis() > deadline) {
							throw e;
						}
						Thread.sleep(100);
					}
				}
				assertEquals(42L, surreal.query("SELECT VALUE v FROM ONLY kept:1").take(0).getLong());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		} finally {
			deleteEventually(dir);
		}
	}

	private static void reopen(String url) {
		try (final Surreal surreal = new Surreal()) {
			surreal.connect(url).useNs("test_ns").useDb("test_db");
			surreal.query("CREATE kept:1 SET v = 42");
		}
		// close() can return before the embedded engine has released the store's lock,
		// so reopening straight away can fail for a few hundred milliseconds.
		final long deadline = System.currentTimeMillis() + 10_000;
		while (true) {
			try (final Surreal surreal = new Surreal()) {
				surreal.connect(url).useNs("test_ns").useDb("test_db");
				assertEquals(42L, surreal.query("SELECT VALUE v FROM ONLY kept:1").take(0).getLong());
				return;
			} catch (SurrealException e) {
				if (System.currentTimeMillis() > deadline) {
					throw e;
				}
				try {
					Thread.sleep(100);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					throw e;
				}
			}
		}
	}

	private static void deleteEventually(Path dir) {
		final long deadline = System.currentTimeMillis() + 10_000;
		while (true) {
			try (Stream<Path> paths = Files.walk(dir)) {
				final List<Path> all = paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
				for (final Path p : all) {
					Files.deleteIfExists(p);
				}
				return;
			} catch (IOException | UncheckedIOException e) {
				if (System.currentTimeMillis() > deadline) {
					return; // best effort: it is a temp directory
				}
				try {
					Thread.sleep(100);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
	}

	@Test
	void grpcRoundTrip() {
		// gRPC is served on the same port as HTTP and WebSocket, from 3.4.
		final String version;
		try (final Surreal ws = TestServer.connect(TestServer.WS_URL)) {
			version = ws.version();
		}
		Assumptions.assumeTrue(Surreal.atLeast(version, 3, 4), "gRPC needs server 3.4+, got " + version);

		try (final Surreal surreal = TestServer.connect(TestServer.WS_URL.replaceFirst("^ws", "grpc"))) {
			surreal.query("CREATE item:1 SET v = 'grpc'");
			assertEquals("grpc", surreal.query("SELECT VALUE v FROM ONLY item:1").take(0).getString());
			assertTrue(surreal.health());
		}
	}
}
