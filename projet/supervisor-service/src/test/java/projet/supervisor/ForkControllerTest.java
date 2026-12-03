package projet.supervisor;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import projet.supervisor.registry.ForkRegistry;
import projet.supervisor.registry.LockedForkRegistry;

/** Le controleur seul (@WebMvcTest), avec un registre verrouille. */
@WebMvcTest(ForkController.class)
@Import(ForkControllerTest.Config.class)
class ForkControllerTest {

	@TestConfiguration
	static class Config {
		@Bean
		ForkRegistry forkRegistry() {
			return new LockedForkRegistry(5, Duration.ZERO);
		}
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ForkRegistry registry;

	@BeforeEach
	void reset() {
		registry.reset();
	}

	private static String body(int philosopher) {
		return "{\"philosopherId\":" + philosopher + "}";
	}

	@Test
	void getIndiqueSiLaFourchetteEstLibre() throws Exception {
		mvc.perform(get("/forks/3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.free").value(true))
				.andExpect(jsonPath("$.owner").value(-1));
	}

	@Test
	void acquireAccordePuisRefuse() throws Exception {
		mvc.perform(post("/forks/3/acquire").contentType(MediaType.APPLICATION_JSON).content(body(2)))
				.andExpect(jsonPath("$.granted").value(true));
		mvc.perform(post("/forks/3/acquire").contentType(MediaType.APPLICATION_JSON).content(body(3)))
				.andExpect(jsonPath("$.granted").value(false));
		mvc.perform(get("/forks/3")).andExpect(jsonPath("$.owner").value(2));
	}

	@Test
	void acquirePairEtReleasePair() throws Exception {
		mvc.perform(post("/forks/acquire-pair").contentType(MediaType.APPLICATION_JSON).content(body(4)))
				.andExpect(jsonPath("$.granted").value(true));
		mvc.perform(get("/forks")).andExpect(jsonPath("$[0].owner").value(4)).andExpect(jsonPath("$[4].owner").value(4));

		mvc.perform(post("/forks/release-pair").contentType(MediaType.APPLICATION_JSON).content(body(4)))
				.andExpect(status().isOk());
		mvc.perform(get("/forks/0")).andExpect(jsonPath("$.free").value(true));
	}

	@Test
	void fourchetteInconnue() throws Exception {
		mvc.perform(get("/forks/9")).andExpect(status().isNotFound());
	}

	@Test
	void philosopheInconnu() throws Exception {
		mvc.perform(post("/forks/1/acquire").contentType(MediaType.APPLICATION_JSON).content(body(42)))
				.andExpect(status().isNotFound());
	}
}
