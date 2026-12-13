package example.health;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HealthControllerTest {
    @Test
    @DisplayName("При локальном запуске используются имя spring-health и версия dev")
    void defaultsToLocalBuild() {
        var controller = new HealthController(new MockEnvironment());

        assertEquals(new HealthController.Health("UP", "spring-health", "dev"), controller.health());
    }

    @Test
    @DisplayName("Изменение имени приложения сохраняет версию по умолчанию")
    void overridesNameOnly() {
        var env = new MockEnvironment().withProperty("spring.application.name", "demo");

        assertEquals(new HealthController.Health("UP", "demo", "dev"), new HealthController(env).health());
    }

    @Test
    @DisplayName("Номер сборки передается без изменений")
    void preservesBuildVersion() {
        var env = new MockEnvironment().withProperty("app.version", "42-1a2b3c4");

        assertEquals("42-1a2b3c4", new HealthController(env).health().version());
    }

    @Test
    @DisplayName("GET /health возвращает HTTP 200 и JSON с параметрами деплоя")
    void servesHealthAsJson() throws Exception {
        var env = new MockEnvironment()
                .withProperty("spring.application.name", "lab-5")
                .withProperty("app.version", "17");
        var mvc = MockMvcBuilders.standaloneSetup(new HealthController(env)).build();

        var response = mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();

        var mapper = JsonMapper.builder().build();
        var expected = mapper.readTree("""
                {"status":"UP","application":"lab-5","version":"17"}
                """);
        assertEquals(expected, mapper.readTree(response.getContentAsByteArray()));
    }
}
