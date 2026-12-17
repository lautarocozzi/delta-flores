package DeltaFlores.web.config;

import DeltaFlores.web.entities.*;
import DeltaFlores.web.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Seeds realistic mock data for every entity. Active only with the "mock" profile.
 * All mock users share the password "mock1234". Idempotent: skipped when
 * the marker user {@value #MARKER_USERNAME} already exists.
 */
@Component
@Profile("mock")
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
@Log4j2
public class MockDataSeeder implements CommandLineRunner {

    static final String MARKER_USERNAME = "mock.superadmin@floresdelta.com";
    private static final String MOCK_PASSWORD = "mock1234";

    private final UserRepository userRepository;
    private final UserSessionRepository userSessionRepository;
    private final SalaRepository salaRepository;
    private final SalaColaboradorRepository salaColaboradorRepository;
    private final ZonaRepository zonaRepository;
    private final CepaRepository cepaRepository;
    private final PlantaRepository plantaRepository;
    private final PlantEventRepository plantEventRepository;
    private final NutrienteRepository nutrienteRepository;
    private final TareaProgramadaRepository tareaProgramadaRepository;
    private final NotificacionRepository notificacionRepository;
    private final FavoriteRepository favoriteRepository;
    private final PostRepository postRepository;
    private final PostReplyRepository postReplyRepository;
    private final PostVoteRepository postVoteRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    @Value("${spring.datasource.url:}")
    private String datasourceUrl;

    /** Fail fast: mock data (known password) must never reach prod or a remote database. */
    private void assertSafeEnvironment() {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException(
                    "MockDataSeeder refused to run: the 'prod' profile is active together with 'mock'.");
        }
        if (!datasourceUrl.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1)([:/].*)?")) {
            throw new IllegalStateException(
                    "MockDataSeeder refused to run: datasource host must be localhost/127.0.0.1, got: " + datasourceUrl);
        }
    }

    @Override
    @Transactional
    public void run(String... args) {
        assertSafeEnvironment();
        if (userRepository.findByUsername(MARKER_USERNAME).isPresent()) {
            log.info("Mock data already present. Skipping MockDataSeeder.");
            return;
        }
        log.info("Seeding mock data...");

        List<User> users = seedUsers();
        seedSessions(users);
        List<Sala> salas = seedSalas(users);
        seedColaboradores(salas, users);
        List<Zona> zonas = seedZonas(salas);
        List<Cepa> cepas = seedCepas(users);
        List<Nutriente> nutrientes = seedNutrientes(users);
        List<Planta> plantas = seedPlantas(users, salas, zonas, cepas);
        seedEventos(plantas, nutrientes);
        seedTareas(users, salas, plantas);
        seedNotificaciones(users);
        seedFavoritos(users, salas, plantas);
        seedForo(users);

        log.info("Mock data seeded: {} users, {} salas, {} plantas.", users.size(), salas.size(), plantas.size());
    }

    private List<Planta> seedPlantas(List<User> users, List<Sala> salas, List<Zona> zonas, List<Cepa> cepas) {
        NuevaEtapa[] etapas = NuevaEtapa.values();
        String[] nombres = {"Aurora", "Brisa", "Cristal", "Delta-01", "Esmeralda", "Fénix", "Gaia", "Halcón", "Isla", "Jade"};
        List<Planta> out = new ArrayList<>();
        for (int i = 0; i < nombres.length; i++) {
            Planta p = new Planta();
            Sala sala = salas.get(i % salas.size());
            Zona zona = zonas.get(i % zonas.size());
            p.setUser(sala.getUser());
            p.setNombre(nombres[i]);
            p.setPublic(i % 2 == 0);
            p.setCepa(cepas.get(i % cepas.size()));
            p.setEtapa(etapas[i % etapas.length]);
            p.setSala(zona.getSala());
            p.setZona(zona);
            p.setColumnaEnZona(i % zona.getColumnas() + 1);
            p.setFilaEnZona(i / zona.getColumnas() + 1);
            p.setUbicacion("Sala " + zona.getSala().getNombre() + " / " + zona.getNombre());
            if (p.getEtapa() == NuevaEtapa.COSECHADA) {
                p.setProduccion(85 + i);
                p.setFechaFin(java.time.LocalDate.now().minusDays(3));
            }
            out.add(plantaRepository.save(p));
        }
        return out;
    }

    private List<User> seedUsers() {
        return userRepository.saveAll(List.of(
                user(MARKER_USERNAME, "Sofía", "Superadmin", AppRole.ROLE_SUPER_ADMIN),
                user("mock.admin@floresdelta.com", "Martín", "Administrador", AppRole.ROLE_ADMIN),
                user("mock.carolina@floresdelta.com", "Carolina", "Mendez", AppRole.ROLE_GROWER),
                user("mock.diego@floresdelta.com", "Diego", "Rivarola", AppRole.ROLE_GROWER),
                user("mock.lucia@floresdelta.com", "Lucía", "Bermúdez", AppRole.ROLE_GROWER)));
    }

    private User user(String email, String nombre, String apellido, AppRole rol) {
        User u = new User();
        u.setUsername(email);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode(MOCK_PASSWORD));
        u.setNombre(nombre);
        u.setApellido(apellido);
        u.setRol(rol);
        return u;
    }

    private void seedSessions(List<User> users) {
        String[] agents = {
                "Mozilla/5.0 (X11; Linux x86_64) Chrome/126.0 Safari/537.36",
                "Mozilla/5.0 (Windows NT 10.0; rv:127.0) Gecko/20100101 Firefox/127.0",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) Version/17.5 Safari/605.1.15"};
        List<UserSession> sessions = new ArrayList<>();
        for (int i = 0; i < users.size(); i++) {
            for (int j = 0; j < 2; j++) {
                UserSession s = new UserSession(users.get(i), sha256("mock-refresh-" + i + "-" + j),
                        "192.168.1." + (10 + i * 2 + j), agents[(i + j) % agents.length]);
                s.setRevoked(j == 1 && i == 0);
                sessions.add(s);
            }
        }
        userSessionRepository.saveAll(sessions);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Sala> seedSalas(List<User> users) {
        return salaRepository.saveAll(List.of(
                sala("Carpa Vegetativa", "Carpa 1.2x1.2 para plantas en vegetación", "18/6", 62.0, 25.0, TipoAmbiente.INTERIOR, users.get(2), true, true),
                sala("Cuarto de Floración", "Sala 3x3 con LED full spectrum", "12/12", 48.0, 24.0, TipoAmbiente.INTERIOR, users.get(2), false, false),
                sala("Patio del Delta", "Cultivo exterior en macetas de 20L", "14/10", 70.0, 22.0, TipoAmbiente.EXTERIOR, users.get(3), true, false)));
    }

    private Sala sala(String nombre, String descripcion, String horasLuz, double humedad, double temp,
                      TipoAmbiente tipo, User owner, boolean isPublic, boolean isPinned) {
        Sala s = new Sala();
        s.setNombre(nombre);
        s.setDescripcion(descripcion);
        s.setHorasLuz(horasLuz);
        s.setHumedad(humedad);
        s.setTemperaturaAmbiente(temp);
        s.setTipoAmbiente(tipo);
        s.setPublic(isPublic);
        s.setPinned(isPinned);
        s.setUser(owner);
        return s;
    }

    private void seedColaboradores(List<Sala> salas, List<User> users) {
        salaColaboradorRepository.saveAll(List.of(
                new SalaColaborador(salas.get(0), users.get(3), TipoColaborador.EDITOR),
                new SalaColaborador(salas.get(0), users.get(4), TipoColaborador.LECTURA),
                new SalaColaborador(salas.get(2), users.get(2), TipoColaborador.EDITOR)));
    }

    private List<Zona> seedZonas(List<Sala> salas) {
        List<Zona> zonas = new ArrayList<>();
        String[] nombres = {"Zona Norte", "Zona Sur"};
        for (Sala sala : salas) {
            for (int i = 0; i < nombres.length; i++) {
                Zona z = new Zona();
                z.setSala(sala);
                z.setNombre(nombres[i]);
                z.setPosicionX(10 + i * 50);
                z.setPosicionY(10);
                z.setColumnas(4);
                z.setFilas(3);
                zonas.add(z);
            }
        }
        return zonaRepository.saveAll(zonas);
    }

    private List<Cepa> seedCepas(List<User> users) {
        return cepaRepository.saveAll(List.of(
                cepa("Northern Lights x Skunk", "Indica", "Dulce, terroso", "18%", "0.5%", "Compacta, ideal interior", "NLS", users.get(2)),
                cepa("Haze x Afghani", "Sativa", "Cítrico, pino", "21%", "0.2%", "Floración larga, mucho estiramiento", "HAF", users.get(2)),
                cepa("Cannatonic", "Híbrida", "Tierra, cítrico suave", "6%", "12%", "Cepa rica en CBD", "CNT", users.get(3)),
                cepa("Cáñamo Fedora 17", "Sativa", "Herbal", "0.2%", "9%", "Cáñamo industrial de bajo THC", "F17", users.get(4))));
    }

    private Cepa cepa(String genetica, String dominancia, String aroma, String thc, String cbd,
                      String detalle, String abreviatura, User owner) {
        Cepa c = new Cepa();
        c.setGeneticaParental(genetica);
        c.setDominancia(dominancia);
        c.setAromaSabor(aroma);
        c.setThc(thc);
        c.setCbd(cbd);
        c.setDetalle(detalle);
        c.setAbreviatura(abreviatura);
        c.setUser(owner);
        return c;
    }

    private List<Nutriente> seedNutrientes(List<User> users) {
        return nutrienteRepository.saveAll(List.of(
                nutriente("Enraizante", "Estimulador de raíces para germinación y plantín", users.get(2)),
                nutriente("Crecimiento A+B", "Base de nitrógeno para vegetación", users.get(2)),
                nutriente("Floración PK", "Fósforo y potasio para floración", users.get(3)),
                nutriente("CalMag", "Suplemento de calcio y magnesio", users.get(3))));
    }

    private Nutriente nutriente(String titulo, String descripcion, User owner) {
        Nutriente n = new Nutriente();
        n.setTitulo(titulo);
        n.setDescripcion(descripcion);
        n.setUser(owner);
        return n;
    }

    /** One event of every subtype; linked through the owning side (Planta.events) only. */
    private void seedEventos(List<Planta> plantas, List<Nutriente> nutrientes) {
        for (int i = 0; i < plantas.size(); i++) {
            Planta p = plantas.get(i);
            List<PlantEvent> events = new ArrayList<>();

            WateringEvent w = new WateringEvent();
            w.setPhAgua(6.0 + (i % 5) * 0.1);
            w.setEcAgua(1.0 + (i % 4) * 0.2);
            w.setTempAgua(20.0 + i % 3);
            events.add(w);

            NutrientEvent n = new NutrientEvent();
            n.setNutriente(nutrientes.get(i % nutrientes.size()));
            events.add(n);

            MeasurementEvent m = new MeasurementEvent();
            m.setHorasLuz(i % 2 == 0 ? "18/6" : "12/12");
            m.setHumedad(55.0 + i);
            m.setTemperaturaAmbiente(23.0 + i % 4);
            m.setAlturaPlanta(15 + i * 6);
            m.setDistanciaLuz(40 + i);
            events.add(m);

            NoteEvent note = new NoteEvent();
            note.setText("Revisión semanal de " + p.getNombre() + ": buen color, sin plagas.");
            note.setMediaUrls(List.of("mock/" + p.getNombre().toLowerCase() + "-1.jpg"));
            events.add(note);

            PruningEvent pr = new PruningEvent();
            pr.setTipoPoda(TipoPoda.values()[i % TipoPoda.values().length]);
            events.add(pr);

            DefoliationEvent d = new DefoliationEvent();
            d.setGradoDefoliacion(GradoDefoliacion.values()[i % GradoDefoliacion.values().length]);
            events.add(d);

            NuevaEtapa[] etapas = NuevaEtapa.values();
            StageChangeEvent sc = new StageChangeEvent();
            int idx = Math.max(1, p.getEtapa().ordinal());
            sc.setEtapaAnterior(etapas[idx - 1]);
            sc.setNuevaEtapa(etapas[idx]);
            events.add(sc);

            p.getEvents().addAll(plantEventRepository.saveAll(events));
            plantaRepository.save(p);
        }
    }

    private void seedTareas(List<User> users, List<Sala> salas, List<Planta> plantas) {
        TipoRecurrencia[] rec = TipoRecurrencia.values();
        List<TareaProgramada> tareas = new ArrayList<>();
        String[] titulos = {"Regar plantas", "Aplicar nutrientes", "Medir pH del agua", "Revisar plagas"};
        for (int i = 0; i < titulos.length; i++) {
            TareaProgramada t = new TareaProgramada();
            t.setTitulo(titulos[i]);
            t.setDescripcion("Tarea de rutina: " + titulos[i].toLowerCase());
            t.setRecurrencia(rec[i % rec.length]);
            t.setFechaProgramada(LocalDateTime.now().plusDays(i + 1));
            t.setFechaProximaEjecucion(LocalDateTime.now().plusDays(i + 1));
            t.setActiva(i != 3);
            t.setCreador(users.get(2));
            t.setUsuarioDestino(users.get(2));
            t.setSalaAsociada(salas.get(0));
            t.setPlantaAsociada(i % 2 == 0 ? plantas.get(i) : null);
            t.setColaboradorAsignado(i % 2 == 1 ? users.get(3) : null);
            tareas.add(t);
        }
        tareaProgramadaRepository.saveAll(tareas);
    }

    private void seedNotificaciones(List<User> users) {
        List<Notificacion> list = new ArrayList<>();
        for (int i = 2; i < users.size(); i++) {
            list.add(new Notificacion("Tarea próxima", "Tenés una tarea de riego programada para mañana.", "TAREA_PROGRAMADA", users.get(i)));
            Notificacion leida = new Notificacion("Nueva respuesta", "Alguien respondió tu publicación en el foro.", "FORO_RESPUESTA", users.get(i));
            leida.setFechaLeida(LocalDateTime.now().minusHours(2));
            list.add(leida);
        }
        notificacionRepository.saveAll(list);
    }

    private void seedFavoritos(List<User> users, List<Sala> salas, List<Planta> plantas) {
        favoriteRepository.saveAll(List.of(
                new Favorite(users.get(3), salas.get(0).getId(), "SALA"),
                new Favorite(users.get(4), salas.get(0).getId(), "SALA"),
                new Favorite(users.get(3), plantas.get(0).getId(), "PLANTA"),
                new Favorite(users.get(4), plantas.get(2).getId(), "PLANTA")));
    }

    private void seedForo(List<User> users) {
        Post debate = postRepository.save(post("¿Cuál es el mejor pH para el riego en vegetación?",
                "Estoy regando con pH 6.2 y noto leves puntas amarillas. ¿Qué rango usan ustedes?",
                TipoPost.DEBATE, CategoriaPost.CULTIVO, users.get(3), false));
        Post guia = postRepository.save(post("Guía de entrenamiento LST paso a paso",
                "Doblar el tallo principal en el cuarto nudo y fijarlo con alambre blando...",
                TipoPost.GUIA, CategoriaPost.GENETICA, users.get(2), true));
        Post nutri = postRepository.save(post("Cuándo empezar con PK en floración",
                "Consulta sobre el momento ideal para introducir fósforo y potasio.",
                TipoPost.DEBATE, CategoriaPost.NUTRICION, users.get(4), false));

        PostReply r1 = postReplyRepository.save(reply(debate, users.get(2),
                "Con 5.8 a 6.3 en tierra vas bien; revisá el drenaje.", true));
        PostReply r2 = postReplyRepository.save(reply(debate, users.get(4), "A mí me funcionó 6.0 estable.", false));
        postReplyRepository.save(reply(nutri, users.get(3), "Yo empiezo en la semana 3 de floración.", false));

        postVoteRepository.saveAll(List.of(
                vote(TipoVoto.UP, debate, null, users.get(2)),
                vote(TipoVoto.UP, guia, null, users.get(3)),
                vote(TipoVoto.DOWN, nutri, null, users.get(3)),
                vote(TipoVoto.UP, null, r1, users.get(3)),
                vote(TipoVoto.DOWN, null, r2, users.get(2))));
    }

    private Post post(String titulo, String contenido, TipoPost tipo, CategoriaPost cat, User autor, boolean hero) {
        return Post.builder().titulo(titulo).contenido(contenido).tipoPost(tipo).categoria(cat)
                .user(autor).isHero(hero).isResuelto(false).vistas(10 + titulo.length()).build();
    }

    private PostReply reply(Post post, User autor, String contenido, boolean solucion) {
        return PostReply.builder().post(post).user(autor).contenido(contenido).isSolucion(solucion).build();
    }

    private PostVote vote(TipoVoto tipo, Post post, PostReply reply, User user) {
        return PostVote.builder().tipo(tipo).post(post).reply(reply).user(user).build();
    }
}
