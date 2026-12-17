# Proposal: Plantas sin ubicar

## Intent

Al borrar una zona, sus plantas quedan con `zona = null`, conservan la `ubicacion` vieja (`"A-F2-C3"`) y **desaparecen de la vista de sala** (`usePlantas.byZona` ignora `zonaId == null`). Como las letras de zona se reusan, `getByUbicacion` (`frontend/src/hooks/usePlantas.ts:37`) puede devolver **plantas fantasma** en una zona "A" nueva. Este cambio las hace visibles en una bandeja "Sin ubicar" por sala, permite reasignarlas, deja elegir qué pasa al borrar una zona y agrega un **historial de zonas** por planta.

**Regla rectora: no se destruye ningún dato.** La `ubicacion` vieja de una planta sin zona es el único rastro de dónde estuvo; se conserva hasta migrarla al historial.

## Scope

**In (PR 1, bandeja):** sin backfill. Fantasmas resueltos del lado de la consulta: `getByUbicacion` ignora plantas con `zonaId == null`; `PlantListView`/`PlantProfile` muestran "Sin ubicar" en vez del string viejo cuando `zonaId == null`. `deleteZona` y `updateUbicacion(zonaId = null)` **no** limpian `ubicacion` (hoy `updateUbicacion` la pone en `""`: se alinea a conservar). `sinUbicar` en `usePlantas`; bloque "Sin ubicar (N)" (solo N > 0); filtro en el listado; botón "Asignar" + invalidación de queries.

**In (PR 2, mover al borrar):** `DELETE /api/zonas/{id}?targetZonaId=` atómico, misma sala, 409 si no entran; diálogo "Mover a zona ___" / "Dejar sin ubicar" (default). Sin cambios.

**In (PR 3, historial):**
- Subtipo `LocationChangeEvent` (`LOCATION_CHANGE`): from/to `zonaId` (nullable) + snapshot de nombre de zona, from/to col/fila, `origin` (`ZONA_DELETED`, `ASSIGNED`, `MOVED_ON_DELETE`, `SWAPPED`, `LEGACY_MIGRATION`), `approximate`.
- Se registra en **todos** los caminos de escritura: `deleteZona` (con y sin destino), `updateUbicacion`, `swapPlantasUbicacion`, create/update de planta si cambia la zona. Recién acá `deleteZona`/`updateUbicacion(null)` limpian `ubicacion`, **después** de registrar el evento.
- Migración one-shot (ver Approach).
- Frontend: evento en timeline/bitácora + vista "Historial de zonas" por planta; entradas aproximadas marcadas.

**Out:** drag & drop; `?sinZona=true`; unique `(zona, col, fila)` en DB; cascada al borrar sala; editar/borrar eventos de ubicación a mano.

## Capabilities

**New:**
- `unplaced-plants`: bandeja por sala, filtro, asignación; `ubicacion` de plantas sin zona se conserva y se ignora en lookups y display.
- `zone-deletion-relocation`: borrado con reubicación atómica opcional.
- `plant-location-history`: `LocationChangeEvent`, cobertura de caminos de escritura, migración legacy, vista "Historial de zonas".

**Modified:** None. Complementa `zonas-y-grid-plantas` (ADDED). `plant-weekly-timeline` muestra el nuevo tipo por su regla genérica de eventos no-`STAGE_CHANGE` (confirmar en spec).

## Approach

- **Bandeja derivada** en el cliente (`GET /api/plantas/sala/{id}` ya trae todo). Cero endpoints en PR 1.
- **Reubicación (PR 2):** una `@Transactional` en `ZonaService`, `checkAccess(EDITOR)` en origen y destino, conserva `(col, fila)` si está libre, si no primeras libres (fila→columna).
- **Historial (PR 3):** un único `LocationHistoryRecorder` invocado desde cada camino, para no duplicar lógica. `PlantEvent.fecha` es `@CreationTimestamp`: los eventos migrados quedan con **fecha de migración** (la real es desconocida) y `approximate = true`.
- **Migración:** el esquema se maneja con `ddl-auto=update`, sin Flyway. **Recomendado:** `ApplicationRunner` (`LegacyUbicacionMigration`, mismo patrón que `DatabaseSeeder`), activable por property. Selecciona `zona IS NULL AND trim(ubicacion) <> ''`; por planta, en una transacción: crea el evento y limpia `ubicacion`. **Idempotente por su propia condición** (limpiar es el marcador); no hace falta tabla de control. Parser: regex sobre el formato de `DtoMapper.generarUbicacion` (`{zona}-F{n}-C{m}`); si no matchea (p.ej. `MockDataSeeder` usa `"Sala X / Zona"`, o texto libre del usuario), guarda el string crudo como snapshot de zona, con col/fila null. Script SQL **descartado**: el parseo y el snapshot en SQL son frágiles y no hay herramienta de migraciones.

## Affected Areas

| Area | PR |
|---|---|
| `backend/.../service/ZonaService.java` | 1, 2, 3 |
| `backend/.../service/PlantaService.java` (`updateUbicacion`, swap, create/update) | 1, 3 |
| `backend/.../controller/ZonaController.java` | 2 |
| `backend/.../entities/LocationChangeEvent.java`, enum de origen, DTO, `DtoMapper` | 3 (new) |
| `backend/.../config/LegacyUbicacionMigration.java` | 3 (new) |
| Tests backend (`ZonaControllerTest`, `PlantaService`, migración) | 1, 2, 3 |
| `frontend/src/hooks/usePlantas.ts` | 1 |
| `frontend/src/components/sala/UnplacedPlantsTray.tsx` | 1 (new) |
| `UnifiedSalaView`, `SalaFilterPanel`, `PlantListView`, `PlantProfile` | 1 |
| `frontend/src/services/api.ts`, `FormularioSala.tsx`, `ZonaGridModal.tsx` | 2 |
| Tipos/Zod de eventos, timeline, bitácora, vista "Historial de zonas" | 3 |

## Chained PR Plan

| PR | Contenido | Líneas | Depende | Rollback |
|---|---|---:|---|---|
| 1 | Filtros de lookup/display, bandeja, filtro, Asignar | 150-200 | — | Revertir; datos intactos |
| 2 | `targetZonaId` + diálogo | 200-250 | 1 | Revertir; borrado vuelve a "sin ubicar" |
| 3 | `LocationChangeEvent`, recorder, migración, UI historial | 250-380 | 2 | Ver Rollback |

## Risks

| Risk | Lik. | Mitigation |
|---|---|---|
| Un camino de escritura sin registrar → historial engañoso | High | Recorder único; test por camino (5); checklist en tasks |
| PR 3 supera 400 líneas | Med | Si el forecast lo excede, partir 3a backend / 3b frontend |
| `ddl-auto=update` no altera check constraints existentes en `event_type`/enums (Postgres) → insert falla | Med | Verificar el DDL real antes de apply; la migración hace `DROP CONSTRAINT IF EXISTS` si aplica |
| Strings no parseables o texto libre del usuario | Med | Snapshot crudo + `approximate`; nunca se descarta |
| Eventos migrados caen en la semana de migración del timeline | Med | Marca visual "aproximado"; documentar |
| PR 2 sin historial hasta PR 3 (movidas con destino no quedan registradas) | Low | Encadenado corto; aceptado |
| Race de celdas sin unique en DB | Med | Una transacción; constraint fuera de alcance |
| `staleTime` 5 min | High | Invalidar plantas y zonas de la sala |
| Sin test runner frontend | Med | Lógica pura chica; `npm run build` + prueba manual |

## Rollback Plan

1. PR 3: desactivar la migración por property; revertir el código. Las filas `LOCATION_CHANGE` quedan huérfanas pero inocuas (`DELETE ... WHERE event_type='LOCATION_CHANGE'` si hace falta). Las `ubicacion` ya migradas siguen recuperables desde el snapshot del evento.
2. PR 2: el `DELETE` ignora el parámetro.
3. PR 1: desaparece la UI; nada se borró.

## Success Criteria

- [ ] PR 1: tras borrar una zona, la planta tiene `zona/col/fila` null y **conserva** `ubicacion`; `getByUbicacion` nunca la devuelve; la UI muestra "Sin ubicar".
- [ ] "Sin ubicar (N)" solo con N > 0; filtro exacto sobre `zonaId == null`; "Asignar" actualiza sin recargar.
- [ ] `DELETE ?targetZonaId=` mueve todas o ninguna; 409 claro; otra sala → rechazado.
- [ ] PR 3: cada uno de los 5 caminos genera exactamente un `LocationChangeEvent` por planta afectada.
- [ ] Migración: toda planta sin zona con `ubicacion` no vacía termina con un evento `LEGACY_MIGRATION` y `ubicacion` vacía; correrla dos veces no duplica.
- [ ] "Historial de zonas" lista zonas pasadas y marca las aproximadas.
- [ ] Tests backend y `npm run build` pasan; cada PR < 400 líneas.
