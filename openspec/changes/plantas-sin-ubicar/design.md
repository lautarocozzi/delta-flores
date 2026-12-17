# Design: Plantas sin ubicar

**Decisión en una línea**: la ubicación pasa a ser **solo derivada** de `zona/col/fila` (el backend ignora el texto libre desde PR 1a). La bandeja "Sin ubicar" se deriva en el cliente. El borrado con destino es una única `@Transactional` con lock pesimista sobre la zona. El historial es un subtipo `LOCATION_CHANGE` escrito por un único `LocationHistoryRecorder`, y ese mismo recorder absorbe la migración legacy (en batch al arrancar y lazy por planta).

Specs: `unplaced-plants`, `zone-deletion-relocation`, `plant-location-history`. Código leído en el working tree de `test/session-management-e2e`.

## 1. Hallazgos que cambian el plan

| Hallazgo (verificado) | Impacto |
|---|---|
| `DtoMapper.plantaDtoToPlanta:171` copia `dto.ubicacion` en create **y** update. `FormularioPlanta:76` manda `ubicacion: data.ubicacion \|\| null` | Si en PR 1 solo se saca el input, un update pisa el legacy con `null`. **Ignorar el campo en el backend va en PR 1a, no en PR 3** |
| `swapPlantasUbicacion` no regenera `ubicacion` | Después de un swap, `getByUbicacion` devuelve la planta equivocada y el snapshot legacy no es confiable. Se arregla en 1a |
| `plantaDtoToPlanta` deja `col/fila` viejas cuando `zona = null` (solo setea si el DTO no es null) | Se anulan junto con la zona (1a) |
| `ZonaController` atrapa `Exception` → 500 **sin body**. `ResourceAlreadyExistsException` no tiene handler global | El 409 de "no entran" se mapea en el controller (§4) |
| Las dos rutas de borrado (`FormularioSala:343`, `ZonaGridModal:311`) **no invalidan plantas**, y hay keys dispersas: `["plantas","sala",n]`, `['plantas','sala',"str"]`, `['plantas-sala',str]`, `["plantas","zona",id]` | Invalidación por prefijo con un helper (§6) |
| `SalaFilterPanel` y `PlantListView` **no están montados** en ninguna página (grep) | El filtro va en el card "Plantas en esta Sala" de `SalaDetailPage`. Hay que ajustar la spec (Open Questions) |
| `PlantSelectorInline` es un selector de plantas para eventos, no un editor de ubicación. El editor real es `ZoneGrid` + `occupiedCells` (`NewPlantForm:125-163`) | "Asignar" reutiliza `ZoneGrid` |
| `api.ts:58,63` usa `PlantEventSchema`, que no está definido ni importado. `npm run build` = `vite build`, que **no typechequea** | Probable ReferenceError en `getPlantEvents`. 3c lo define. La verificación agrega `tsc --noEmit` |
| `plantEventToPlantEventDto` lanza `IllegalArgumentException` ante un subtipo desconocido | Sin el branch en el mapper, `GET /plantas/{id}/events` da 500. Entity y mapper van en el mismo PR (3a) |

## 2. Decisiones de arquitectura

| Decisión | Opciones | Elección y por qué |
|---|---|---|
| Ubicación libre en la API | Rechazar con 400 / ignorar y derivar | **Ignorar y derivar**, desde **1a**. `ZonaGridModal` y los bundles cacheados siguen mandando `ubicacion`, así que un 400 rompería clientes viejos. Hacerlo en 1a (no en 3) evita el wipe de legacy descrito en §1 |
| Input del formulario | Sacarlo en PR 1 / en PR 3 | **PR 1a**, junto con el ignore del backend, para que no se acumule más texto libre |
| `ubicacion` en la respuesta | Columna cruda / derivada al leer | **Derivada si `zona != null`** (`plantaToPlantaDto`). Si no hay zona, devuelve la columna (el frontend muestra "Sin ubicar"). Corrige filas ya desfasadas (swaps viejos, mock `"Sala X / Zona"`) sin migrar |
| `ubicacion` de plantas sin zona | Exponer la columna / exponer `""` | **DTO devuelve `""` si `zona == null`; la columna en DB no se toca**. Tanto el texto legacy como los strings derivados que quedaron obsoletos al desasignar conviven en la columna y **ambos** se migran en PR 3 como historial aproximado (los derivados parsean con el regex), así que la migración no necesita distinguirlos. La migración lee la entidad, no el DTO |
| Lookup por celda | String `ubicacion` / campos | **Campos**: `getByUbicacion` compara `zonaId != null && zonaNombre && filaEnZona && columnaEnZona`. Los fantasmas desaparecen por construcción |
| Race de celdas (PR 2) | Unique en DB (fuera de alcance) / SERIALIZABLE + retry / `@Version` en Zona / **lock pesimista** | **`PESSIMISTIC_WRITE` sobre la fila de la zona destino** (`SELECT … FOR UPDATE`) en **todos** los caminos que ocupan celdas: relocación, `createPlanta`, `updatePlanta`, `updateUbicacion`. Un lock solo en la relocación no serializa contra una asignación individual. SERIALIZABLE obliga a reintentar y `@Version` no versiona celdas. Para evitar deadlock, la relocación lockea origen y destino en orden de id ascendente. Swap no ocupa celdas nuevas: no lockea |
| FK en el evento | FK nullable / ids planos + snapshot | **Ids planos + snapshot de nombre**. Con `ddl-auto=update` Hibernate crea la FK sin `ON DELETE`, y entonces `deleteZona` fallaría. Con `SET NULL` se perdería el id |
| Valores de `origin` | 5 de la spec / agregar `UNASSIGNED` | **Los 5 de la spec**. `updateUbicacion(null)` usa `ASSIGNED` con `to = null`, y la UI lo muestra como "Desasignada" |
| Legacy | Solo runner / runner + lazy | **Ambos, en el recorder**. Si una planta legacy se asigna antes de que corra la migración (o con la property apagada), el recorder primero emite su `LEGACY_MIGRATION`. El texto no se pierde nunca |
| Check constraint de `event_type` | Ignorar / SQL manual / guard | **`PlantEventSchemaGuard`** (§5) |
| Ubicación de la bandeja | `SalaDetailPage` / dentro de `UnifiedSalaView` | **`UnifiedSalaView`**: ya llama `usePlantas(salaId)` y se monta en Sala, Salas y Profile. Recibe la prop `canEdit` (default `false`, así la vista pública queda read-only) |

## 3. PR 1 — derivación y bandeja

**Backend (1a)**
- `DtoMapper.plantaDtoToPlanta`: borrar la línea 171. Si `zona == null`, setear `col/fila = null`. Nuevo `public static String derivarUbicacion(Planta p)` que devuelve `generarUbicacion(...)` o `null` si no hay zona.
- `PlantaService.createPlanta`: después del mapper, `ubicacion = zona != null ? derivar : ""`. `updatePlanta`: si hay zona, deriva; si no, **no toca** el valor (preserva el legacy). `updateUbicacion(null)`: se borra `setUbicacion("")`, la columna se conserva. `swap`: deriva ambas plantas.
- `ZonaService.deleteZona`: sin cambios (ya conserva la columna).

**Frontend**
- `usePlantas`: `sinUbicar = plantas.filter(p => p.zonaId == null)` y `getByUbicacion` por campos. `SalaZoneContext` lo re-expone.
- `lib/plantLocation.ts`: `isUnplaced(p)` y `formatPlantLocation(p)` (devuelve "Sin ubicar" o el derivado). Se usa en `PlantProfile:114` y `PlantListView:73`.
- Formularios: en `NewPlantForm` salen el schema `ubicacion` (44), el default (91), el fallback (196-197, 207) y los inputs (464-480). Los inputs se reemplazan por un hint: "La sala no tiene zonas: la planta quedará Sin ubicar". En `FormularioPlanta` salen 19, 62, 76 y 205-213, reemplazados por un texto read-only con "Sin ubicar · asignala desde la vista de sala".
- **1b** `components/sala/UnplacedPlantsTray.tsx`: se renderiza solo si N > 0. Muestra el header "Sin ubicar (N)", filas con `Link` a `/plant/:id` y "Asignar" (solo si `canEdit && zonas.length > 0`). "Asignar" abre un `Dialog` con `ZoneGrid` (`editable`, `occupiedCells` armado como en `NewPlantForm:125`) y "Confirmar" llama a `apiService.updateUbicacion`. Si sale bien, toast e invalidación. Ante un 409, toast "Celda ocupada" e invalidación, y la planta queda en la bandeja.
- `UnifiedSalaView`: la bandeja se renderiza **en ambas ramas** (también cuando la sala no tiene zonas: ahí todas las plantas están sin ubicar).
- Filtro: chip "Sin ubicar (N)" en el card de plantas de `SalaDetailPage`, sobre `zonaId == null`.

## 4. PR 2 — borrado con destino

`ZonaService.deleteZona(Long id, Long targetZonaId)` (el de un argumento delega con `null`):

```
lock(min(id,target)), lock(max(id,target))   // zonaRepository.findByIdForUpdate
checkAccess(origen.sala, EDITOR); target != id; target.sala == origen.sala   else IllegalArgumentException
plantas = origen.getPlantas() ordenadas (fila, col, id)
libres  = celdas de target no ocupadas, orden fila→columna
if plantas.size() > libres.size(): throw ZonaSinCapacidadException(n, libres, targetId)   // antes de mutar
pasada 1: conserva (col,fila) si está dentro de los límites y libre
pasada 2: al resto le asigna libres.next()
setZona(target), ubicacion = derivar; [3a: recorder MOVED_ON_DELETE]; delete(origen)
```

Hibernate hace flush de los UPDATE antes de los DELETE, así que la FK `zona_id` ya apunta al destino cuando se borra el origen.

**Mapeo (en `ZonaController`, no en `GlobalExceptionHandler`)**: así se evita el conflicto con el handler 400 que agrega el PR #1 de la otra cadena, y se respeta el patrón local de try/catch. Tipo de retorno `ResponseEntity<?>`, `@RequestParam(required = false) Long targetZonaId`.

```json
409 { "timestamp": "...", "status": 409, "error": "ZONA_SIN_CAPACIDAD",
      "message": "La zona B tiene 3 celdas libres y hay 5 plantas para mover.",
      "plantasAMover": 5, "celdasLibres": 3, "targetZonaId": 12 }
400 { "timestamp": "...", "status": 400, "message": "La zona destino debe ser de la misma sala." }
```

Los 404 y 403 quedan como hoy. `message` es lo que lee `ApiError.fromAxiosError`. Para eso, `api.deleteZona(id, targetZonaId?)` pasa a envolver el error con `ApiError` (hoy no lo hace).

**Frontend (2b)**: `components/sala/DeleteZonaDialog.tsx` (AlertDialog). Si la zona tiene 0 plantas, es un confirm simple. Si no, un RadioGroup con **"Dejar sin ubicar" (default)** o "Mover a zona [Select]". Cada opción se muestra como "Zona B · 6 libres", deshabilitada con "(no entran)" si libres < N (el backend igual revalida). Ante un 409, toast con `message` y el diálogo queda abierto. Reemplaza los `confirm()` de `FormularioSala:353` y `ZonaGridModal:306`.

## 5. PR 3 — historial

**Entity** `LocationChangeEvent extends PlantEvent`, `@DiscriminatorValue("LOCATION_CHANGE")`. Todas las columnas son nullables (single-table):
`from_zona_id`, `to_zona_id` (Long, **sin FK**); `from_zona_nombre`, `to_zona_nombre` (varchar); `from_columna`, `from_fila`, `to_columna`, `to_fila` (Integer, base 0 como `columnaEnZona`); `origin` (`@Enumerated(STRING)`, `LocationChangeOrigin`); `approximate` (`Boolean`: wrapper, porque las otras filas del single-table son NULL); `legacy_ubicacion` (varchar, string crudo, solo en `LEGACY_MIGRATION`).

**DDL con `ddl-auto=update`**: Hibernate 6.6 (Boot 3.5.6) agrega las columnas nuevas, y el check de `origin` nace con todos los valores. Lo que **no** hace es reescribir un check existente sobre `event_type`. Antes de apply, verificar con:
`select conname, pg_get_constraintdef(oid) from pg_constraint where conrelid = to_regclass('plant_events') and contype = 'c';`

`config/PlantEventSchemaGuard` (`InitializingBean`, `@DependsOn("entityManagerFactory")`, con `JdbcTemplate`) corre **después** del schema update y **antes** de que Tomcat acepte tráfico. Hace `DROP CONSTRAINT` de cada check cuya definición mencione `event_type` y no contenga `LOCATION_CHANGE`. Es idempotente y no-op si no existe. Se elige drop y no recreate porque el enum Java es la fuente de verdad y un recreate habría que mantenerlo con cada subtipo nuevo.

**Recorder** (`service/LocationHistoryRecorder`):

```java
public record Snapshot(Long zonaId, String zonaNombre, Integer columna, Integer fila) {
    static Snapshot of(Planta p); boolean unplaced(); }
@Transactional(propagation = MANDATORY) void record(Planta p, Snapshot from, LocationChangeOrigin o);
@Transactional(propagation = MANDATORY) boolean migrateLegacy(Planta p);          // 3b
```

`record`: `to = Snapshot.of(p)`. Si `from.equals(to)`, no hace nada. [3b: si `from.unplaced()` y la columna legacy no está vacía, primero llama `migrateLegacy(p)`.] Crea el evento con `plantas = List.of(p)`, `approximate = false` y lo guarda con `PlantEventRepository`. [3b: si `to.unplaced()`, `p.setUbicacion("")` **después** del save, en la misma tx.] No lee el `SecurityContext`, así que sirve para el runner.

**Call sites** (protocolo: `from = Snapshot.of(p)` → mutar → `record`):

| # | Camino | origin |
|---|---|---|
| 1 | `ZonaService.deleteZona` sin destino, por planta | `ZONA_DELETED` |
| 2 | `ZonaService.deleteZona` con destino, por planta | `MOVED_ON_DELETE` |
| 3 | `PlantaService.updateUbicacion` (con zona o `null`) | `ASSIGNED` |
| 4 | `PlantaService.swapPlantasUbicacion`, 2 llamadas | `SWAPPED` |
| 5a | `PlantaService.createPlanta` con zona (`from` vacío) | `ASSIGNED` |
| 5b | `PlantaService.updatePlanta`: snapshot **antes** de `plantaDtoToPlanta` | `ASSIGNED` |

`MockDataSeeder` queda fuera: es seed y escribe por repositorio.

**Migración** (`config/LegacyUbicacionMigration`, `ApplicationRunner`, `@ConditionalOnProperty("app.migrations.legacy-ubicacion.enabled", matchIfMissing = true)`):
- Está activa por default porque es idempotente y cuesta 1 query cuando no hay nada. Se apaga para rollback.
- Toma `PlantaRepository.findIdsUnplacedWithLegacyUbicacion()` (`zona is null and trim(ubicacion) <> ''`). Por id, en una `TransactionTemplate` con `REQUIRES_NEW`: recarga, rechequea la condición (otro request pudo asignarla) y llama `migrateLegacy`.
- Si una planta falla, se loguea WARN con id y valor, y se continúa. Esa planta reintenta en el próximo arranque.
- Loguea INFO con candidatas al inicio y `migradas / fallidas / saltadas` al final.
- Idempotencia: limpiar la columna es la marca; no hace falta una tabla de control.

`LegacyUbicacionParser`: `^(.+)-F(\d+|\?)-C(\d+|\?)$` (con `(.+)` greedy, un nombre con guiones como `Zona-Norte` también matchea). Pasa a base 0 y `?` se vuelve `null`. Si matchea, setea `from_zona_nombre/fila/columna`. Si no (`"Sala X / Zona"`, texto libre), deja nombre, col y fila en `null`. En **ambos** casos se setea `legacy_ubicacion = raw`, `approximate = true` y `to = vacío`. Nunca se busca la zona por nombre: las letras se reusan y ese es justamente el bug de los fantasmas.

**DTO y wire**: `LocationChangeEventDto` con `eventType: "LOCATION_CHANGE"` y los campos camelCase (`fromZonaId` … `legacyUbicacion`, `origin`, `approximate`). Es solo lectura: no hay controller de alta, y los controllers por tipo no lo encuentran (sus repos filtran por discriminador), así que es inmutable.

**Frontend (3c)**:
- `DTOSchemas`: `PlantEventSchema` (base con `.passthrough()`, se importa en `api.ts`) y `LocationChangeEventSchema` (`eventType: z.literal("LOCATION_CHANGE")` + campos nullables + `origin: z.enum([...5])`).
- `BackendEvent`: se agrega a la unión con sus campos.
- `lib/locationHistory.ts`: `formatLocation(side)` devuelve "Zona A · F2 C3", el `"raw"` legacy entre comillas o "Sin ubicar". `originLabel(e)` devuelve "Zona eliminada", "Movida al borrar zona", "Asignada" o "Desasignada" (`ASSIGNED` con `to` vacío), "Rotación" y "Dato previo migrado".
- `components/plants/LocationHistoryCard.tsx` en `PlantDetailPage`, junto a `PlantProfile`: filtra los eventos que ya están cargados (sin endpoint nuevo) y los ordena `(fecha, id)` ascendente. Cada fila muestra `from → to`, la etiqueta y la fecha. Si es `approximate`, se agrega un Badge "aprox." con el tooltip "Fecha y posición aproximadas (migrado)".
- `plants/EventCard`: ícono 📍, detalle `from → to` y **oculta editar/borrar** para `LOCATION_CHANGE`. Se agregan entradas en `bitacora/EventCard`, `MasterLogTable`, `MasterFilterBar`, `EventTypeIcon` y `EventFilters` con la etiqueta "Ubicación (sistema)".

## 6. Invalidación de queries

`lib/plantQueries.ts`: `invalidatePlantLocationQueries(qc)` invalida los prefijos `["plantas"]`, `["plantas-sala"]`, `["zonas"]`, `["salas"]`, `["planta"]`, `["plantEvents"]`, `["allEvents"]` y `["allEventsForMetrics"]`. Se invalida por prefijo porque las keys mezclan number y string: solo se refetchean las queries activas y el costo es bajo. Lo usan Asignar, `DeleteZonaDialog`, `FormularioSala` y `ZonaGridModal`.

## 7. PRs y líneas

El total supera lo estimado en la propuesta: se parte en 1a/1b, 2a/2b y 3a/3b/3c.

| PR | Archivos | Líneas |
|---|---|---:|
| 1a | `DtoMapper`, `PlantaService`, `ZonaControllerTest` (+3 casos), `DtoMapperTest` (+2), `usePlantas`, `SalaZoneContext`, `lib/plantLocation.ts` (nuevo), `PlantProfile`, `PlantListView`, `NewPlantForm`, `FormularioPlanta` | 180-220 |
| 1b | `lib/plantQueries.ts`, `UnplacedPlantsTray.tsx` (nuevos), `UnifiedSalaView`, `SalaDetailPage`, `SalasPage`, `FormularioSala`, `ZonaGridModal` | 200-250 |
| 2a | `ZonaRepository` (`findByIdForUpdate`), `ZonaService`, `PlantaService` (3 lookups con lock), `ZonaSinCapacidadException` (nuevo), `ZonaController`, `ZonaControllerTest` | 230-280 |
| 2b | `api.ts`, `DeleteZonaDialog.tsx` (nuevo), `FormularioSala`, `ZonaGridModal` | 160-200 |
| 3a | `LocationChangeEvent`, `LocationChangeOrigin`, `LocationChangeEventDto`, `PlantEventSchemaGuard`, `LocationHistoryRecorder` (nuevos), `DtoMapper`, `ZonaService`, `PlantaService`, `LocationHistoryRecorderTest` (nuevo) | 340-390 |
| 3b | `LegacyUbicacionParser` + test, `LegacyUbicacionMigration` + test (nuevos), recorder (legacy + limpieza), `PlantaRepository`, `application.properties` | 220-260 |
| 3c | `DTOSchemas`, `api.ts`, `Eventos.ts`, `lib/locationHistory.ts`, `LocationHistoryCard.tsx` (nuevos), `PlantDetailPage`, `plants/EventCard`, `bitacora/{EventCard,MasterLogTable,MasterFilterBar}`, `EventTypeIcon`, `EventFilters` | 200-240 |

Orden de la cadena: 1a → 1b → 2a → 2b → 3a → 3b → 3c. 3a depende de 2a (call site #2).

## 8. Testing

| PR | Qué | Cómo |
|---|---|---|
| 1a | Delete conserva la columna. `updateUbicacion(null)` la conserva. POST con `"estante raro"` y zona da el valor derivado; sin zona, `""`. PUT sin zona no pisa el legacy. Swap regenera. La respuesta deriva si hay zona | `ZonaControllerTest` (MockMvc, `@Transactional`), `DtoMapperTest` |
| 2a | Conserva coords. Colisión va a la primera libre fila→col. 409 con body y **nada cambió** (zona y plantas intactas). Otra sala, destino = origen: 400. Destino inexistente: 404. Colaborador LECTURA: 403 | `@Nested DeleteWithTarget` en `ZonaControllerTest`. Opcional: test sin `@Transactional` con dos hilos sobre el mismo destino |
| 3a | 6 call sites: exactamente 1 evento por planta afectada con from/to/origin. Update sin cambio de celda: 0. `GET /plantas/{id}/events` serializa `LOCATION_CHANGE`. El guard deja `event_type` sin un check que excluya el tipo | `LocationHistoryRecorderTest` (`@SpringBootTest`) |
| 3b | Parser: `A-F2-C3`, `AB-F10-C1`, `Zona-Norte-F1-C2`, `A-F?-C3`, `Sala X / Zona`, blanco. Migración: evento + `""`. Correrla dos veces no duplica. Lazy: asignar una legacy da 2 eventos (`LEGACY_MIGRATION` y después `ASSIGNED`) | Unit puro + `@SpringBootTest` invocando `run()` |
| Front | Sin runner | `npm run lint`, `npx tsc --noEmit -p tsconfig.app.json` (sin errores nuevos en archivos tocados respecto del baseline; `vite build` no typechequea) y `npm run build`, más checklist manual con datos del perfil `mock` |

Backend: `cd backend && DB_PORT=5434 SPRING_PROFILES_ACTIVE=minio,mock ./mvnw test -Dtest=...`, con `DB_NAME`/`DB_USERNAME`/`DB_PASSWORD` del DB de test.

## 9. Migración y rollout

- **Release gate**: entre 1b y 3b, "Asignar" de una planta legacy sobrescribe su `ubicacion`, y el historial todavía no existe. Se recomienda **`feature-branch-chain`**: solo el tracker llega a main y a producción, con 3b incluido. Con `stacked-to-main`, no deployar 1b–3a a producción sin 3b.
- Guard y migración corren al arrancar. Rollback de 3b: `app.migrations.legacy-ubicacion.enabled=false` y revert. Los valores ya migrados se recuperan desde `legacy_ubicacion`. Las filas `LOCATION_CHANGE` huérfanas son inocuas.
- El drop del check no se revierte. Es inocuo: las columnas enum siguen validadas por la app.

## 10. Open questions

- [ ] **Spec**: `SalaFilterPanel` no está montado en ningún lado. ¿Se acepta mover el filtro a `SalaDetailPage` (diseño) o se monta el panel?
- [ ] **Spec**: ¿`ASSIGNED` con `to` vacío alcanza para "desasignada", o se agrega `UNASSIGNED`?
- [ ] ¿El orquestador confirma `feature-branch-chain` por el release gate de §9?
- [ ] Confirmar en runtime que `PlantEventSchema` hoy rompe `getPlantEvents` (si es así, 3c es también un bugfix).
