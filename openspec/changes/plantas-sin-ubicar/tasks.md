# Tasks: Plantas sin ubicar

Siete PRs encadenados (`feature-branch-chain`). Tracker: `feat/plantas-sin-ubicar`. PR 1a apunta al tracker; cada PR siguiente apunta a la rama del anterior. Solo el tracker mergea a `main`.

**Release gate**: ningún PR intermedio se despliega a producción. Entre 1b y 3b, "Asignar" puede pisar el texto legacy sin que exista historial todavía. El tracker se mergea a `main` solo cuando 3c está completo.

Orden fijo (decisión del usuario): 1a → 1b → 2a → 2b → 3a → 3b → 3c. 3a depende de 2a.

Spec IDs: `UP-n` = `unplaced-plants` (1 conservación, 2 fantasmas, 3 derivada/sin texto libre, 4 bandeja, 5 filtro, 6 asignar, 7 acceso). `ZD-n` = `zone-deletion-relocation` (1 destino opcional, 2 celdas, 3 409, 4 validaciones, 5 diálogo). `LH-n` = `plant-location-history` (1 evento, 2 call sites, 3 limpieza, 4 migración, 5 fecha, 6 visualización, 7 inmutables).

Comandos de verificación:
- Backend: `cd backend && DB_PORT=5434 ./mvnw test -Dspring.profiles.active=minio,mock -Dtest=...` (DB `flores-delta-db-test`).
- Frontend: `cd frontend && npx tsc --noEmit -p tsconfig.app.json && npm run build` (sin runner de tests; `vite build` no typechequea). Sin errores nuevos respecto del baseline.
- Nota: `PlantEventSchema` falta en `api.ts:58,63` (se corrige en 3c). Si `tsc` lo marca en un PR previo y bloquea, corregirlo en ese PR y avisarlo en la descripción.

## PR 1a — Derivación de ubicación (base: `feat/plantas-sin-ubicar`)

Rama: `feat/plantas-sin-ubicar-1a-derivacion`

- [x] 1a.1 `DtoMapper.java`: borrar línea 171 (`setUbicacion(dto.ubicacion)`); con `zona == null` anular col/fila; agregar `derivarUbicacion(Planta)`. `UP-3`
- [x] 1a.2 `DtoMapper.plantaToPlantaDto`: devolver `ubicacion` derivada si `zona != null`. `UP-3`
- [x] 1a.3 `PlantaService.java`: create deriva (o `""` sin zona); update deriva solo con zona (preserva legacy); `updateUbicacion(null)` no toca `ubicacion`; swap deriva ambas. `UP-1`, `UP-3`
- [x] 1a.4 `usePlantas.ts` + `SalaZoneContext.tsx`: exponer `sinUbicar`; `getByUbicacion` por campos (`zonaId != null`). `UP-2`, `UP-4`
- [x] 1a.5 `lib/plantLocation.ts` (nuevo): `isUnplaced`, `formatPlantLocation`; usar en `PlantProfile.tsx:114` y `PlantListView.tsx:73`. `UP-2`
- [x] 1a.6 `NewPlantForm.tsx` y `FormularioPlanta.tsx`: sacar schema/default/payload/inputs de `ubicacion`; hint read-only "Sin ubicar". `UP-3`
- [x] 1a.7 Tests: `ZonaControllerTest` (+3: delete y `updateUbicacion(null)` conservan columna; POST con `"estante raro"` con/sin zona; PUT sin zona no pisa legacy) y `DtoMapperTest` (+2: derivación, swap regenera). `UP-1`, `UP-2`, `UP-3`

Verificación: `-Dtest=ZonaControllerTest,DtoMapperTest` + tsc/build.
Commits: `fix(backend): derivar ubicacion de zona/col/fila e ignorar texto libre`; `refactor(frontend): quitar input de ubicacion y mostrar Sin ubicar`.
Forecast: 180-220 líneas, riesgo Bajo.
Notas de PR (1a): la API devuelve `ubicacion = ""` para plantas sin zona (la columna en DB no se toca). Pre-existente y sin cambios: un PUT sin `zonaId` desasigna una planta ubicada.

## PR 1b — Bandeja y filtro (base: rama de 1a)

Rama: `feat/plantas-sin-ubicar-1b-bandeja`

- [x] 1b.1 `lib/plantQueries.ts` (nuevo): `invalidatePlantLocationQueries(qc)` por prefijos (§6 del design). `UP-6`
- [x] 1b.2 `components/sala/UnplacedPlantsTray.tsx` (nuevo): header "Sin ubicar (N)" solo si N>0, `Link` a `/plant/:id`, "Asignar" solo con `canEdit && zonas.length > 0`. `UP-4`
- [x] 1b.3 Dialog de Asignar con `ZoneGrid` (`editable`, `occupiedCells`) + `apiService.updateUbicacion`; 409 da toast "Celda ocupada" y la planta queda. `UP-6`
- [x] 1b.4 `UnifiedSalaView.tsx`: renderizar la bandeja en ambas ramas (con y sin zonas), prop `canEdit` default `false`; revisar `SalasPage.tsx`. `UP-4`, `UP-7`
- [x] 1b.5 `SalaDetailPage.tsx`: chip "Sin ubicar (N)" en el card "Plantas en esta Sala", filtra `zonaId == null`. `UP-5`
- [x] 1b.6 `FormularioSala.tsx` y `ZonaGridModal.tsx`: invalidar con el helper tras borrar zona. `ZD-5`
- [ ] 1b.7 Checklist manual (perfil `mock`): bandeja, Asignar OK, celda ocupada, filtro, vista pública sin botón. `UP-4`-`UP-6`

Verificación: tsc + `npm run lint` + `npm run build`.
Commits: `feat(frontend): bandeja Sin ubicar con asignacion de celda`; `feat(frontend): filtro Sin ubicar en detalle de sala`.
Forecast: 200-250 líneas, riesgo Bajo.

## PR 2a — Borrado con destino, backend (base: rama de 1b)

Rama: `feat/plantas-sin-ubicar-2a-borrado-backend`

- [ ] 2a.1 `ZonaRepository`: `findByIdForUpdate` (`PESSIMISTIC_WRITE`). `ZD-3`
- [ ] 2a.2 `ZonaSinCapacidadException` (nuevo) con `plantasAMover`, `celdasLibres`, `targetZonaId`. `ZD-3`
- [ ] 2a.3 `ZonaService.deleteZona(id, targetZonaId)`: lock en orden de id, validaciones y `checkAccess(EDITOR)` en ambas salas, pasada 1 conserva coords, pasada 2 primeras libres, chequeo de capacidad antes de mutar; el de 1 argumento delega con `null`. `ZD-1`, `ZD-2`, `ZD-4`
- [ ] 2a.4 `PlantaService`: lock sobre la zona destino en `createPlanta`, `updatePlanta`, `updateUbicacion`. `UP-6`
- [ ] 2a.5 `ZonaController`: `@RequestParam(required=false) targetZonaId`, `ResponseEntity<?>`; 409 `ZONA_SIN_CAPACIDAD` con body, 400 otra sala o destino igual, 404/403 como hoy. `ZD-3`, `ZD-4`
- [ ] 2a.6 `ZonaControllerTest`: `@Nested DeleteWithTarget` (conserva coords, colisión, 409 sin cambios, otra sala 400, destino=origen 400, inexistente 404, LECTURA 403). `ZD-1`-`ZD-4`

Verificación: `-Dtest=ZonaControllerTest`.
Commits: `feat(backend): borrar zona moviendo plantas a zona destino`; `test(backend): casos de borrado con destino`.
Forecast: 230-280 líneas, riesgo Medio (locks y deadlocks).

## PR 2b — Diálogo de borrado (base: rama de 2a)

Rama: `feat/plantas-sin-ubicar-2b-borrado-dialogo`

- [ ] 2b.1 `api.ts`: `deleteZona(id, targetZonaId?)` envuelve el error con `ApiError`. `ZD-5`
- [ ] 2b.2 `components/sala/DeleteZonaDialog.tsx` (nuevo): 0 plantas = confirm simple; si no, RadioGroup "Dejar sin ubicar" (default) / "Mover a zona", libres por zona, "(no entran)". 409 muestra toast con `message` y el diálogo sigue abierto. `ZD-5`
- [ ] 2b.3 `FormularioSala.tsx:353` y `ZonaGridModal.tsx:306`: reemplazar `confirm()` por el diálogo e invalidar con el helper. `ZD-5`
- [ ] 2b.4 Checklist manual: default sin destino, mover, 409, destino deshabilitado. `ZD-5`

Verificación: tsc + lint + build.
Commit: `feat(frontend): dialogo de borrado de zona con destino`.
Forecast: 160-200 líneas, riesgo Bajo.

## PR 3a — Historial, backend (base: rama de 2b)

Rama: `feat/plantas-sin-ubicar-3a-historial-backend`

- [ ] 3a.1 Antes de aplicar: correr la query de checks de `plant_events` (§5 del design) y anotar el resultado.
- [ ] 3a.2 `LocationChangeEvent`, `LocationChangeOrigin` (5 valores), `LocationChangeEventDto` (nuevos). `LH-1`
- [ ] 3a.3 `config/PlantEventSchemaGuard` (`@DependsOn("entityManagerFactory")`): dropea checks de `event_type` sin `LOCATION_CHANGE`; idempotente. `LH-1`
- [ ] 3a.4 `service/LocationHistoryRecorder`: `Snapshot`, `record` (MANDATORY, no-op si `from == to`). `LH-2`
- [ ] 3a.5 `DtoMapper`: branch del mapper para `LOCATION_CHANGE` (evita 500 en `/plantas/{id}/events`). `LH-1`
- [ ] 3a.6 Cablear los 6 call sites (`ZonaService` x2; `PlantaService`: `updateUbicacion`, swap, create, update con snapshot previo). `LH-2`
- [ ] 3a.7 `LocationHistoryRecorderTest` (`@SpringBootTest`): 1 evento por planta/camino, update sin cambio = 0, serialización, guard. `LH-1`, `LH-2`

Verificación: `-Dtest=LocationHistoryRecorderTest,ZonaControllerTest`.
Commits: `feat(backend): evento LOCATION_CHANGE y recorder de historial`; `feat(backend): registrar historial en caminos de escritura`.
Forecast: 340-390 líneas, riesgo **Alto** (límite del presupuesto). Si pasa de 400 al implementar: separar tests en un PR 3a-bis.

## PR 3b — Migración legacy (base: rama de 3a)

Rama: `feat/plantas-sin-ubicar-3b-migracion-legacy`

- [ ] 3b.1 `LegacyUbicacionParser` (`^(.+)-F(\d+|\?)-C(\d+|\?)$`, base 0, `?` = null) + test unitario (6 casos del design). `LH-4`
- [ ] 3b.2 `PlantaRepository.findIdsUnplacedWithLegacyUbicacion()`. `LH-4`
- [ ] 3b.3 Recorder: `migrateLegacy` y migración lazy desde `record`; limpiar `ubicacion` después del save en la misma tx. `LH-3`, `LH-4`, `LH-5`
- [ ] 3b.4 `LegacyUbicacionMigration` (`ApplicationRunner`, `REQUIRES_NEW` por planta, WARN y continúa); property `app.migrations.legacy-ubicacion.enabled` en `application.properties`. `LH-4`
- [ ] 3b.5 Tests `@SpringBootTest`: evento + `""`, idempotencia, fallo parcial, desactivada, lazy (2 eventos), rollback si falla el registro. `LH-3`, `LH-4`

Verificación: `-Dtest=LegacyUbicacionParserTest,LegacyUbicacionMigrationTest,LocationHistoryRecorderTest`.
Commits: `feat(backend): migrar ubicacion legacy al historial`; `test(backend): parser y migracion legacy`.
Forecast: 220-260 líneas, riesgo Medio.

## PR 3c — Historial, frontend (base: rama de 3b)

Rama: `feat/plantas-sin-ubicar-3c-historial-ui`

- [ ] 3c.1 `DTOSchemas.ts`: `PlantEventSchema` (base `.passthrough()`) y `LocationChangeEventSchema`; importar en `api.ts:58,63`. Corrige el bug existente. `LH-6`
- [ ] 3c.2 `Eventos.ts`: agregar a la unión `BackendEvent`. `LH-6`
- [ ] 3c.3 `lib/locationHistory.ts`: `formatLocation`, `originLabel`. `LH-6`
- [ ] 3c.4 `components/plants/LocationHistoryCard.tsx` en `PlantDetailPage.tsx`; orden `(fecha, id)`, Badge "aprox.". `LH-5`, `LH-6`
- [ ] 3c.5 `plants/EventCard`: 📍, `from → to`, sin editar/borrar. `LH-7`
- [ ] 3c.6 `bitacora/{EventCard,MasterLogTable,MasterFilterBar}`, `EventTypeIcon`, `EventFilters`: "Ubicación (sistema)". `LH-6`
- [ ] 3c.7 Checklist manual: historial con evento aproximado, zona borrada, bitácora, sin acciones de edición. `LH-5`-`LH-7`

Verificación: tsc (sin `PlantEventSchema` faltante) + lint + build.
Commits: `fix(frontend): definir PlantEventSchema faltante`; `feat(frontend): historial de ubicaciones en ficha y bitacora`.
Forecast: 200-240 líneas, riesgo Bajo.

## Review Workload Forecast

| Field | Value |
|---|---|
| Estimated changed lines | 1a 180-220 · 1b 200-250 · 2a 230-280 · 2b 160-200 · 3a 340-390 · 3b 220-260 · 3c 200-240 · **total 1530-1840** |
| 400-line budget risk | High (total); por PR: Bajo salvo 3a (Alto) y 2a/3b (Medio) |
| Chained PRs recommended | Yes |
| Suggested split | 1a → 1b → 2a → 2b → 3a → 3b → 3c |
| Delivery strategy | auto-chain |
| Chain strategy | feature-branch-chain |

```text
Decision needed before apply: No
Chained PRs recommended: Yes
Chain strategy: feature-branch-chain
400-line budget risk: High
```

| Unit | Goal | Likely PR | Base |
|---|---|---|---|
| 1 | Derivación + sin texto libre | 1a | tracker `feat/plantas-sin-ubicar` |
| 2 | Bandeja, Asignar, filtro | 1b | rama 1a |
| 3 | Borrado con destino (backend) | 2a | rama 1b |
| 4 | Diálogo de borrado | 2b | rama 2a |
| 5 | Evento, recorder, guard | 3a | rama 2b |
| 6 | Migración legacy | 3b | rama 3a |
| 7 | Historial en UI | 3c | rama 3b |

Cada PR queda dentro de 400 líneas, con rollback propio. Si un PR child muestra cambios del anterior, la base está mal: retargetear antes de revisar. Sin `size:exception`.
