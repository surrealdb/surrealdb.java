package com.surrealdb.integration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.surrealdb.Surreal;
import com.surrealdb.SurrealException;

public class IntegrationTest {

	// Skipped on Windows: SurrealDB is not started there in CI (the start-surrealdb
	// action supports Linux and macOS runners).
	@Test
	@EnabledOnOs({OS.LINUX, OS.MAC})
	void surrealdb_websocket() {
		// When SurrealDB is running at localhost:8000 (e.g. in CI), connect and verify.
		try (Surreal surreal = new Surreal()) {
			assertDoesNotThrow(
					() -> surreal.connect(System.getenv().getOrDefault("SURREALDB_URL", "ws://localhost:8000"))
							.useNs("test").useDb("test"));
		}
	}

	// Runs on every OS, Windows included, so that CI opens a persistent embedded
	// database there. SurrealKV once failed on Windows CI with "Access is denied
	// (os error 5)"; running it again shows whether it still does on engine 4.0.
	@Test
	void connectSurrealKV() throws SurrealException, IOException {
		final Path dataDir = Paths.get(System.getProperty("user.dir"), "build", "surrealkv-it",
				"kv-" + System.nanoTime());
		Files.createDirectories(dataDir);
		try (final Surreal surreal = new Surreal()) {
			String path = dataDir.toAbsolutePath().toString().replace('\\', '/');
			surreal.connect("surrealkv://" + path).useNs("test").useDb("test");
		}
	}

	@Test
	void surreal_db_memory() throws SurrealException {
		try (Surreal surreal = new Surreal()) {
			surreal.connect("memory");
		}
	}
}
