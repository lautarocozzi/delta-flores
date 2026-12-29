package DeltaFlores.web.controller;

import DeltaFlores.web.dto.PlantaDto;
import DeltaFlores.web.dto.SalaDto;
import DeltaFlores.web.dto.ZonaDto;
import DeltaFlores.web.entities.*;
import DeltaFlores.web.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.TestExecutionEvent;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for Zona CRUD and related plant-zona interactions.
 * <p>
 * Requires a running PostgreSQL instance (see application.properties).
 * All tests are transactional and roll back after each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Rollback
class ZonaControllerTest {

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SalaRepository salaRepository;

    @Autowired
    private ZonaRepository zonaRepository;

    @Autowired
    private PlantaRepository plantaRepository;

    @Autowired
    private CepaRepository cepaRepository;

    @Autowired
    private SalaColaboradorRepository salaColaboradorRepository;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    // Shared test data
    private User testUser;
    private User outsiderUser;
    private User adminUser;
    private Sala testSala;
    private Cepa testCepa;
    private Planta testPlanta;
    private Zona testZona;

    @BeforeEach
    void setUp() {
        // Create admin user (used by @WithMockUser for admin operations)
        if (!userRepository.findByUsername("zona_test_admin").isPresent()) {
            adminUser = new User();
            adminUser.setUsername("zona_test_admin");
            adminUser.setEmail("zona_test_admin@test.local");
            adminUser.setPassword(passwordEncoder.encode("test1234"));
            adminUser.setNombre("Admin");
            adminUser.setApellido("Test");
            adminUser.setRol(AppRole.ROLE_SUPER_ADMIN);
            adminUser.setFechaRegistro(LocalDate.now());
            adminUser = userRepository.save(adminUser);
        } else {
            adminUser = userRepository.findByUsername("zona_test_admin").get();
        }

        // Create grower user
        if (!userRepository.findByUsername("zona_test_grower").isPresent()) {
            testUser = new User();
            testUser.setUsername("zona_test_grower");
            testUser.setEmail("zona_test_grower@test.local");
            testUser.setPassword(passwordEncoder.encode("test1234"));
            testUser.setNombre("Grower");
            testUser.setApellido("Test");
            testUser.setRol(AppRole.ROLE_GROWER);
            testUser.setFechaRegistro(LocalDate.now());
            testUser = userRepository.save(testUser);
        } else {
            testUser = userRepository.findByUsername("zona_test_grower").get();
        }

        // Create an outsider user: not owner, not collaborator of any test sala
        outsiderUser = userRepository.findByUsername("zona_test_outsider").orElseGet(() -> {
            User u = new User();
            u.setUsername("zona_test_outsider");
            u.setEmail("zona_test_outsider@test.local");
            u.setPassword(passwordEncoder.encode("test1234"));
            u.setNombre("Outsider");
            u.setApellido("Test");
            u.setRol(AppRole.ROLE_GROWER);
            u.setFechaRegistro(LocalDate.now());
            return userRepository.save(u);
        });

        // Create a sala
        if (testSala == null || !salaRepository.findById(testSala.getId()).isPresent()) {
            testSala = new Sala();
            testSala.setNombre("Test Sala Zonas");
            testSala.setUser(adminUser);
            testSala.setTipoAmbiente(TipoAmbiente.INTERIOR);
            testSala = salaRepository.save(testSala);
        }

        // Read-only collaborator of the sala
        User lecturaUser = userRepository.findByUsername("zona_test_lectura").orElseGet(() -> {
            User u = new User();
            u.setUsername("zona_test_lectura");
            u.setEmail("zona_test_lectura@test.local");
            u.setPassword(passwordEncoder.encode("test1234"));
            u.setNombre("Lectura");
            u.setApellido("Test");
            u.setRol(AppRole.ROLE_GROWER);
            u.setFechaRegistro(LocalDate.now());
            return userRepository.save(u);
        });

        // Grower is an EDITOR collaborator of the sala (write access per SalaService.checkAccess)
        grantEditor(testSala, testUser);

        if (salaColaboradorRepository.findBySalaIdAndUserId(testSala.getId(), lecturaUser.getId()).isEmpty()) {
            salaColaboradorRepository.save(new SalaColaborador(testSala, lecturaUser, TipoColaborador.LECTURA));
        }

        // Create a cepa
        if (testCepa == null || !cepaRepository.findById(testCepa.getId()).isPresent()) {
            testCepa = new Cepa();
            testCepa.setGeneticaParental("Test Genetica");
            testCepa.setAbreviatura("TST");
            testCepa.setUser(adminUser);
            testCepa = cepaRepository.save(testCepa);
        }

        // Create a zona
        if (testZona == null || !zonaRepository.findById(testZona.getId()).isPresent()
                || !testZona.getSala().getId().equals(testSala.getId())) {
            testZona = new Zona();
            testZona.setNombre("Zona A");
            testZona.setSala(testSala);
            testZona.setPosicionX(0);
            testZona.setPosicionY(0);
            testZona.setColumnas(4);
            testZona.setFilas(4);
            testZona = zonaRepository.save(testZona);
        }

        // Create a planta assigned to the zona
        if (testPlanta == null || !plantaRepository.findById(testPlanta.getId()).isPresent()) {
            testPlanta = new Planta();
            testPlanta.setNombre("Test Planta Zona");
            testPlanta.setUser(adminUser);
            testPlanta.setCepa(testCepa);
            testPlanta.setSala(testSala);
            testPlanta.setEtapa(NuevaEtapa.VEGETACION);
            testPlanta.setZona(testZona);
            testPlanta.setColumnaEnZona(1);
            testPlanta.setFilaEnZona(2);
            testPlanta.setUbicacion("Zona-A-F3-C2");
            testPlanta = plantaRepository.save(testPlanta);
            // Keep the inverse side in sync: everything runs in one transaction/persistence context,
            // so the zona's plantas collection would otherwise stay empty in memory.
            testZona.getPlantas().add(testPlanta);
        }

        // Flush to ensure all entities are persisted before test methods
        userRepository.flush();
        salaRepository.flush();
        zonaRepository.flush();
        plantaRepository.flush();
    }

    private void grantEditor(Sala sala, User user) {
        if (salaColaboradorRepository.findBySalaIdAndUserId(sala.getId(), user.getId()).isEmpty()) {
            salaColaboradorRepository.save(new SalaColaborador(sala, user, TipoColaborador.EDITOR));
        }
    }

    private PlantaDto getPlantaDto(Long id) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/plantas/{id}", id))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), PlantaDto.class);
    }

    // =========================================================================
    // Zona CRUD Tests
    // =========================================================================

    @Nested
    @DisplayName("GET /api/zonas/sala/{salaId}")
    class GetZonasBySala {

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return zones for a given sala")
        void testGetZonasBySala() throws Exception {
            MvcResult result = mockMvc.perform(get("/api/zonas/sala/{salaId}", testSala.getId()))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andReturn();

            String json = result.getResponse().getContentAsString();
            List<ZonaDto> zonas = objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, ZonaDto.class));

            assertThat(zonas).isNotEmpty();
            assertThat(zonas).anyMatch(z -> z.getNombre().equals("Zona A"));
        }

        @Test
        @WithUserDetails(value = "zona_test_outsider", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 403 for a user with no access to the sala")
        void testGetZonasBySalaForbiddenForOutsider() throws Exception {
            mockMvc.perform(get("/api/zonas/sala/{salaId}", testSala.getId()))
                    .andExpect(status().isForbidden());
        }

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return empty list when sala has no zones")
        void testGetZonasBySalaEmpty() throws Exception {
            // Create a sala with no zones
            Sala emptySala = new Sala();
            emptySala.setNombre("Empty Sala");
            emptySala.setUser(adminUser);
            emptySala.setTipoAmbiente(TipoAmbiente.INTERIOR);
            emptySala = salaRepository.save(emptySala);
            grantEditor(emptySala, testUser);

            mockMvc.perform(get("/api/zonas/sala/{salaId}", emptySala.getId()))
                    .andExpect(status().isOk())
                    .andExpect(content().json("[]"));
        }
    }

    @Nested
    @DisplayName("POST /api/zonas")
    class CreateZona {

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should create a new zona and return it")
        void testCreateZona() throws Exception {
            ZonaDto newZona = new ZonaDto();
            newZona.setSalaId(testSala.getId());
            newZona.setNombre("Zona B");
            newZona.setPosicionX(1);
            newZona.setPosicionY(0);
            newZona.setColumnas(3);
            newZona.setFilas(3);

            String json = objectMapper.writeValueAsString(newZona);

            MvcResult result = mockMvc.perform(post("/api/zonas")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.salaId").value(testSala.getId()))
                    .andExpect(jsonPath("$.columnas").value(3))
                    .andExpect(jsonPath("$.filas").value(3))
                    .andReturn();

            ZonaDto created = objectMapper.readValue(
                    result.getResponse().getContentAsString(), ZonaDto.class);
            assertThat(created.getId()).isNotNull();
            // ZonaService ignores the requested name and assigns the next free letter ("Zona A" is not
            // a letter-only name, so it does not count as used) => "A"
            assertThat(created.getNombre()).isEqualTo("A");
            long sameName = zonaRepository.findBySalaId(testSala.getId()).stream()
                    .filter(z -> created.getNombre().equals(z.getNombre())).count();
            assertThat(sameName).isEqualTo(1);
        }

        @Test
        @WithUserDetails(value = "zona_test_outsider", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should reject create with 403 for a user with no access to the sala")
        void testCreateZonaForbiddenForOutsider() throws Exception {
            ZonaDto newZona = new ZonaDto();
            newZona.setSalaId(testSala.getId());
            newZona.setNombre("Zona C");
            newZona.setPosicionX(1);
            newZona.setPosicionY(0);
            newZona.setColumnas(3);
            newZona.setFilas(3);

            mockMvc.perform(post("/api/zonas")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(newZona)))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("PUT /api/zonas/{id}")
    class UpdateZona {

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should update an existing zona")
        void testUpdateZona() throws Exception {
            ZonaDto update = new ZonaDto();
            update.setNombre("Zona A Updated");
            update.setPosicionX(2);
            update.setPosicionY(1);
            update.setColumnas(5);
            update.setFilas(5);

            mockMvc.perform(put("/api/zonas/{id}", testZona.getId())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(update)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.nombre").value("Zona A Updated"))
                    .andExpect(jsonPath("$.columnas").value(5))
                    .andExpect(jsonPath("$.filas").value(5));
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 404 when updating non-existent zona")
        void testUpdateZonaNotFound() throws Exception {
            ZonaDto update = new ZonaDto();
            update.setNombre("Ghost");
            update.setPosicionX(0);
            update.setPosicionY(0);
            update.setColumnas(3);
            update.setFilas(3);

            mockMvc.perform(put("/api/zonas/{id}", 99999L)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(update)))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("DELETE /api/zonas/{id}")
    class DeleteZona {

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should keep the stored ubicacion column when the zona is deleted")
        void testDeleteZonaKeepsUbicacion() throws Exception {
            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId()))
                    .andExpect(status().isNoContent());

            em.flush();
            em.clear();
            Planta updatedPlanta = plantaRepository.findById(testPlanta.getId()).orElseThrow();
            assertThat(updatedPlanta.getUbicacion()).isEqualTo("Zona-A-F3-C2");

            // API hides the stale string for unplaced plants
            assertThat(getPlantaDto(testPlanta.getId()).getUbicacion()).isEmpty();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should delete zona and nullify planta references")
        void testDeleteZonaNullifiesPlantReferences() throws Exception {
            // Push to DB and detach so the service loads a realistic persistent state
            entityManager.flush();
            entityManager.clear();

            // Verify planta initially references the zona
            assertThat(testPlanta.getZona()).isNotNull();
            assertThat(testPlanta.getZona().getId()).isEqualTo(testZona.getId());

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId()))
                    .andExpect(status().isNoContent());

            // Verify planta's zona reference is nullified (re-read from DB)
            entityManager.flush();
            entityManager.clear();
            Planta updatedPlanta = plantaRepository.findById(testPlanta.getId()).orElseThrow();
            assertThat(updatedPlanta.getZona()).isNull();
            assertThat(updatedPlanta.getColumnaEnZona()).isNull();
            assertThat(updatedPlanta.getFilaEnZona()).isNull();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 404 when deleting non-existent zona")
        void testDeleteZonaNotFound() throws Exception {
            mockMvc.perform(delete("/api/zonas/{id}", 99999L))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("DELETE /api/zonas/{id}?targetZonaId=")
    class DeleteWithTarget {

        private Zona zona(String nombre, Sala sala, int columnas, int filas) {
            Zona z = new Zona();
            z.setNombre(nombre);
            z.setSala(sala);
            z.setColumnas(columnas);
            z.setFilas(filas);
            return zonaRepository.save(z);
        }

        private Planta planta(Zona zona, int col, int fila) {
            Planta p = new Planta();
            p.setNombre("Planta " + col + "-" + fila);
            p.setUser(adminUser);
            p.setCepa(testCepa);
            p.setSala(zona.getSala());
            p.setEtapa(NuevaEtapa.VEGETACION);
            p.setZona(zona);
            p.setColumnaEnZona(col);
            p.setFilaEnZona(fila);
            p = plantaRepository.save(p);
            zona.getPlantas().add(p);
            return p;
        }

        // Detach everything so the request loads the state from the database
        private void flushAndClear() {
            em.flush();
            em.clear();
        }

        private void assertCell(Planta planta, Zona zona, int col, int fila, String ubicacion) {
            Planta stored = plantaRepository.findById(planta.getId()).orElseThrow();
            assertThat(stored.getZona().getId()).isEqualTo(zona.getId());
            assertThat(stored.getColumnaEnZona()).isEqualTo(col);
            assertThat(stored.getFilaEnZona()).isEqualTo(fila);
            if (ubicacion != null) {
                assertThat(stored.getUbicacion()).isEqualTo(ubicacion);
            }
        }

        private void assertNothingChanged() {
            flushAndClear();
            assertThat(zonaRepository.findById(testZona.getId())).isPresent();
            assertCell(testPlanta, testZona, 1, 2, "Zona-A-F3-C2");
        }

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should keep the cell when it is free in the target and re-derive ubicacion")
        void testKeepsCoordinates() throws Exception {
            Zona target = zona("Zona B", testSala, 4, 4);
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", target.getId().toString()))
                    .andExpect(status().isNoContent());

            flushAndClear();
            assertThat(zonaRepository.findById(testZona.getId())).isEmpty();
            assertCell(testPlanta, target, 1, 2, "Zona-B-F3-C2");
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should give colliding or out-of-bounds plants the first free cells by row then column")
        void testRelocatesCollisions() throws Exception {
            Planta free = planta(testZona, 1, 0);
            Planta outOfBounds = planta(testZona, 3, 3);
            // Processed first and colliding: its first free cell is the one "free" must keep
            Planta early = planta(testZona, 0, 0);
            Zona target = zona("Zona B", testSala, 2, 3);
            Planta occupantA = planta(target, 1, 2); // same cell as testPlanta
            Planta occupantB = planta(target, 0, 0);
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", target.getId().toString()))
                    .andExpect(status().isNoContent());

            flushAndClear();
            assertCell(free, target, 1, 0, "Zona-B-F1-C2");
            assertCell(early, target, 0, 1, "Zona-B-F2-C1");
            assertCell(testPlanta, target, 1, 1, "Zona-B-F2-C2");
            assertCell(outOfBounds, target, 0, 2, "Zona-B-F3-C1");
            assertCell(occupantA, target, 1, 2, null);
            assertCell(occupantB, target, 0, 0, null);
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 409 and change nothing when the plants do not fit")
        void testNotEnoughCapacity() throws Exception {
            Planta second = planta(testZona, 0, 0);
            Zona target = zona("Zona B", testSala, 2, 1);
            planta(target, 0, 0);
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", target.getId().toString()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.timestamp").exists())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.error").value("ZONA_SIN_CAPACIDAD"))
                    .andExpect(jsonPath("$.message").value("La zona Zona B tiene 1 celdas libres y hay 2 plantas para mover."))
                    .andExpect(jsonPath("$.plantasAMover").value(2))
                    .andExpect(jsonPath("$.celdasLibres").value(1))
                    .andExpect(jsonPath("$.targetZonaId").value(target.getId()));

            assertNothingChanged();
            assertCell(second, testZona, 0, 0, null);
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 400 for a target in another sala")
        void testTargetInAnotherSala() throws Exception {
            Sala otherSala = new Sala();
            otherSala.setNombre("Otra Sala");
            otherSala.setUser(adminUser);
            otherSala.setTipoAmbiente(TipoAmbiente.INTERIOR);
            otherSala = salaRepository.save(otherSala);
            Zona target = zona("Zona B", otherSala, 4, 4);
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", target.getId().toString()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("La zona destino debe ser de la misma sala."));

            assertNothingChanged();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 400 when the target is the zona being deleted")
        void testTargetEqualsSource() throws Exception {
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", testZona.getId().toString()))
                    .andExpect(status().isBadRequest());

            assertNothingChanged();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 404 for a non-existent target")
        void testTargetNotFound() throws Exception {
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", "99999999"))
                    .andExpect(status().isNotFound());

            assertNothingChanged();
        }

        @Test
        @WithUserDetails(value = "zona_test_lectura", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 403 for a LECTURA collaborator")
        void testForbiddenForReadOnlyCollaborator() throws Exception {
            Zona target = zona("Zona B", testSala, 4, 4);
            flushAndClear();

            mockMvc.perform(delete("/api/zonas/{id}", testZona.getId())
                            .param("targetZonaId", target.getId().toString()))
                    .andExpect(status().isForbidden());

            assertNothingChanged();
        }

        @Test
        @DisplayName("findByIdForUpdate should take a pessimistic write lock")
        void testLookupForUpdateLocks() throws Exception {
            Lock lock = ZonaRepository.class.getMethod("findByIdForUpdate", Long.class)
                    .getAnnotation(Lock.class);
            assertThat(lock.value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
        }
    }

    @Nested
    @DisplayName("GET /api/zonas/{zonaId}/plantas")
    class GetPlantasByZona {

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return plantas assigned to the zona")
        void testGetPlantasByZona() throws Exception {
            MvcResult result = mockMvc.perform(get("/api/zonas/{zonaId}/plantas", testZona.getId()))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andReturn();

            String json = result.getResponse().getContentAsString();
            List<PlantaDto> plantas = objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, PlantaDto.class));

            assertThat(plantas).isNotEmpty();
            assertThat(plantas).anyMatch(p -> p.getNombre().equals("Test Planta Zona"));
        }

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should include ubicacion and cepa info in response")
        void testPlantasIncludeUbicacionAndCepa() throws Exception {
            MvcResult result = mockMvc.perform(get("/api/zonas/{zonaId}/plantas", testZona.getId()))
                    .andExpect(status().isOk())
                    .andReturn();

            String json = result.getResponse().getContentAsString();
            List<PlantaDto> plantas = objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, PlantaDto.class));

            assertThat(plantas).isNotEmpty();
            PlantaDto planta = plantas.stream()
                    .filter(p -> p.getNombre().equals("Test Planta Zona"))
                    .findFirst().orElseThrow();

            assertThat(planta.getUbicacion()).isEqualTo("Zona-A-F3-C2");
            assertThat(planta.getZonaId()).isEqualTo(testZona.getId());
            assertThat(planta.getZonaNombre()).isEqualTo("Zona A");
            assertThat(planta.getCepaId()).isEqualTo(testCepa.getId());
            assertThat(planta.getSalaId()).isEqualTo(testSala.getId());
        }

        @Test
        @WithUserDetails(value = "zona_test_grower", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 404 when zona does not exist")
        void testGetPlantasByZonaNotFound() throws Exception {
            mockMvc.perform(get("/api/zonas/{zonaId}/plantas", 99999L))
                    .andExpect(status().isNotFound());
        }
    }

    // =========================================================================
    // Derived-only ubicacion (unplaced-plants)
    // =========================================================================

    @Nested
    @DisplayName("ubicacion is derived, never free text")
    class DerivedUbicacion {

        private PlantaDto plantaDto(String ubicacion, Long zonaId, Integer col, Integer fila) {
            PlantaDto dto = new PlantaDto();
            dto.setNombre("Planta derivada");
            dto.setEtapa(NuevaEtapa.VEGETACION);
            dto.setSalaId(testSala.getId());
            dto.setCepaId(testCepa.getId());
            dto.setUbicacion(ubicacion);
            dto.setZonaId(zonaId);
            dto.setColumnaEnZona(col);
            dto.setFilaEnZona(fila);
            return dto;
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("should return 400 when assigning a plant to a zona of another sala")
        void testAssignToZonaOfAnotherSala() throws Exception {
            Sala otherSala = new Sala();
            otherSala.setNombre("Sala ajena");
            otherSala.setUser(outsiderUser);
            otherSala.setTipoAmbiente(TipoAmbiente.INTERIOR);
            otherSala = salaRepository.save(otherSala);
            Zona foreign = new Zona();
            foreign.setNombre("Zona B");
            foreign.setSala(otherSala);
            foreign.setColumnas(4);
            foreign.setFilas(4);
            foreign = zonaRepository.save(foreign);
            String body = objectMapper.writeValueAsString(plantaDto(null, foreign.getId(), 0, 0));

            mockMvc.perform(put("/api/plantas/{id}/ubicacion", testPlanta.getId())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"zonaId\":" + foreign.getId() + ",\"columna\":0,\"fila\":0}"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(post("/api/plantas").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(put("/api/plantas/{id}", testPlanta.getId())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("updateUbicacion(null) keeps the stored ubicacion column")
        void testUnassignKeepsUbicacion() throws Exception {
            MvcResult res = mockMvc.perform(put("/api/plantas/{id}/ubicacion", testPlanta.getId())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"zonaId\":null}"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(objectMapper.readValue(res.getResponse().getContentAsString(), PlantaDto.class)
                    .getUbicacion()).isEmpty();

            em.flush();
            em.clear();
            Planta updated = plantaRepository.findById(testPlanta.getId()).orElseThrow();
            assertThat(updated.getZona()).isNull();
            assertThat(updated.getUbicacion()).isEqualTo("Zona-A-F3-C2");
            assertThat(getPlantaDto(testPlanta.getId()).getUbicacion()).isEmpty();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("POST ignores free-text ubicacion and derives it from zona/col/fila")
        void testCreateIgnoresFreeTextWithZona() throws Exception {
            MvcResult result = mockMvc.perform(post("/api/plantas")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    plantaDto("estante raro", testZona.getId(), 3, 3))))
                    .andExpect(status().isCreated())
                    .andReturn();

            PlantaDto created = objectMapper.readValue(result.getResponse().getContentAsString(), PlantaDto.class);
            assertThat(created.getUbicacion()).isEqualTo("Zona-A-F4-C4");
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("POST without zona ignores free text and stores an empty ubicacion")
        void testCreateIgnoresFreeTextWithoutZona() throws Exception {
            MvcResult result = mockMvc.perform(post("/api/plantas")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    plantaDto("estante raro", null, null, null))))
                    .andExpect(status().isCreated())
                    .andReturn();

            PlantaDto created = objectMapper.readValue(result.getResponse().getContentAsString(), PlantaDto.class);
            assertThat(created.getZonaId()).isNull();
            Planta stored = plantaRepository.findById(created.getId()).orElseThrow();
            assertThat(stored.getUbicacion()).isEmpty();
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("PUT without zona does not overwrite a stored legacy ubicacion")
        void testUpdateWithoutZonaPreservesLegacy() throws Exception {
            Planta legacy = new Planta();
            legacy.setNombre("Planta legacy");
            legacy.setUser(adminUser);
            legacy.setCepa(testCepa);
            legacy.setSala(testSala);
            legacy.setEtapa(NuevaEtapa.VEGETACION);
            legacy.setUbicacion("Sala X / Zona");
            legacy = plantaRepository.save(legacy);

            PlantaDto dto = plantaDto("otro texto", null, null, null);
            dto.setNombre("Planta legacy editada");

            mockMvc.perform(put("/api/plantas/{id}", legacy.getId())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(dto)))
                    .andExpect(status().isOk());

            Planta updated = plantaRepository.findById(legacy.getId()).orElseThrow();
            assertThat(updated.getNombre()).isEqualTo("Planta legacy editada");
            assertThat(updated.getUbicacion()).isEqualTo("Sala X / Zona");
        }

        private Planta placedPlanta(String nombre, int col, int fila) {
            Planta p = new Planta();
            p.setNombre(nombre);
            p.setUser(adminUser);
            p.setCepa(testCepa);
            p.setSala(testSala);
            p.setEtapa(NuevaEtapa.VEGETACION);
            p.setZona(testZona);
            p.setColumnaEnZona(col);
            p.setFilaEnZona(fila);
            p.setUbicacion("stale");
            return plantaRepository.save(p);
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("PUT on a placed plant ignores junk ubicacion and re-derives it")
        void testUpdatePlacedPlantRederives() throws Exception {
            PlantaDto dto = plantaDto("junk", testZona.getId(), 1, 2);
            dto.setNombre("Test Planta Zona");

            mockMvc.perform(put("/api/plantas/{id}", testPlanta.getId())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(dto)))
                    .andExpect(status().isOk());

            em.flush();
            em.clear();
            assertThat(plantaRepository.findById(testPlanta.getId()).orElseThrow().getUbicacion())
                    .isEqualTo("Zona-A-F3-C2");
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("swap of two placed plants re-derives both persisted ubicaciones")
        void testSwapTwoPlacedPlants() throws Exception {
            Planta other = placedPlanta("Otra planta", 3, 0);
            em.flush();

            mockMvc.perform(put("/api/plantas/{a}/swap/{b}", testPlanta.getId(), other.getId()))
                    .andExpect(status().isOk());

            em.flush();
            em.clear();
            assertThat(plantaRepository.findById(testPlanta.getId()).orElseThrow().getUbicacion())
                    .isEqualTo("Zona-A-F1-C4");
            assertThat(plantaRepository.findById(other.getId()).orElseThrow().getUbicacion())
                    .isEqualTo("Zona-A-F3-C2");
        }

        @Test
        @WithUserDetails(value = "zona_test_admin", userDetailsServiceBeanName = "userService", setupBefore = TestExecutionEvent.TEST_EXECUTION)
        @DisplayName("swap of a placed and an unplaced plant derives the placed one and hides the other")
        void testSwapPlacedWithUnplaced() throws Exception {
            Planta unplaced = new Planta();
            unplaced.setNombre("Sin ubicar");
            unplaced.setUser(adminUser);
            unplaced.setCepa(testCepa);
            unplaced.setSala(testSala);
            unplaced.setEtapa(NuevaEtapa.VEGETACION);
            unplaced.setUbicacion("legacy raro");
            unplaced = plantaRepository.save(unplaced);
            em.flush();

            mockMvc.perform(put("/api/plantas/{a}/swap/{b}", testPlanta.getId(), unplaced.getId()))
                    .andExpect(status().isOk());

            em.flush();
            em.clear();
            Planta nowPlaced = plantaRepository.findById(unplaced.getId()).orElseThrow();
            assertThat(nowPlaced.getZona()).isNotNull();
            assertThat(nowPlaced.getUbicacion()).isEqualTo("Zona-A-F3-C2");

            Planta nowUnplaced = plantaRepository.findById(testPlanta.getId()).orElseThrow();
            assertThat(nowUnplaced.getZona()).isNull();
            assertThat(nowUnplaced.getUbicacion()).isEqualTo("Zona-A-F3-C2"); // column kept
            assertThat(getPlantaDto(testPlanta.getId()).getUbicacion()).isEmpty();
            assertThat(getPlantaDto(unplaced.getId()).getUbicacion()).isEqualTo("Zona-A-F3-C2");
        }
    }
}
