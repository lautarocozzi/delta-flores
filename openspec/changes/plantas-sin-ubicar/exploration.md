# Exploración: Plantas sin ubicar

**Cambio**: `plantas-sin-ubicar` · **Fecha**: 2026-12-17 · **Ref leída**: working tree de `test/session-management-e2e` (sin diferencias con `docs/readme-ops-guide` en `ZonaService`, `PlantaService` y `usePlantas`)

## Decisión de partida

Las plantas sin zona se agrupan en una **bandeja virtual "Sin ubicar" por sala**, derivada de los datos (`planta.sala_id = X AND zona_id IS NULL`). No hay entidad nueva ni zona especial. Elegida por el usuario (opción A) frente a una zona "bandeja" física (contamina el modelo: una zona tiene grilla) y a bloquear el borrado (fricción).

## Estado actual

### Backend

- `Planta.sala` es `nullable = false`; `zona`, `columnaEnZona`, `filaEnZona` son opcionales. Una planta nunca queda fuera de una sala.
- `ZonaService.deleteZona` (`ZonaService.java:138`) valida `checkAccess(EDITOR)` y anula `zona`/`columnaEnZona`/`filaEnZona` de sus plantas.
  - **Bug**: no resetea `planta.ubicacion`, que queda con texto viejo (ej. `"A-F2-C3"`). `PlantaService.updateUbicacion(zonaId = null)` sí la resetea a `""`. Los dos caminos son inconsistentes y `getByUbicacion` puede devolver plantas fantasma.
- Hoy ya se pueden crear plantas sin zona: `PlantaService` create/update solo validan la grilla si `zonaId != null`, y `NewPlantForm` trata la zona como opcional. La bandeja cubre ambos orígenes: plantas huérfanas por borrado y plantas nunca ubicadas.
- `GET /api/plantas/sala/{salaId}` (`PlantaController:192`) ya devuelve **todas** las plantas de la sala, incluidas las de `zonaId == null`.
- `PUT updateUbicacion(plantaId, zonaId, col, fila)` valida límites de grilla y ocupación de celda (`existsOtherAtCell`). Es el camino natural para "asignar a una celda". Existe también `swapPlantasUbicacion`.
- `DELETE /api/zonas/{id}` no recibe parámetros.

### Frontend

- `usePlantas(salaId)` llama a `getPlantasBySala`. Su agrupación `byZona` **ignora en silencio** las plantas con `zonaId == null`: hoy son invisibles en la vista de sala.
- `UnifiedSalaView.tsx` solo renderiza el "Mapa de Zonas"; no hay UI para plantas sin ubicar.
- Grilla: `ZonaBlock` y `ZonaGridModal` (incluye "Rotar" = swap).
- Editor de ubicación: `PlantSelectorInline` + `ZoneGrid` (`components/plants`), usado por `NewPlantForm` y `FormularioPlanta`.
- Borrado de zona: `FormularioSala.tsx:340-353` y `ZonaGridModal.tsx:308`; `api.ts:260` `deleteZona(id)`.

### Acceso

- Mutaciones de zona: `salaService.checkAccess(sala, EDITOR)`. `updateUbicacion`: `checkOwnership(planta)`. Lecturas: `checkAccess`, con bypass para salas públicas.
- La bandeja es un filtro sobre datos ya autorizados: no necesita reglas nuevas. Cualquier endpoint nuevo debe usar `checkAccess(EDITOR)`.

### Eventos

- `PlantEvent` es single-table (discriminador `event_type`) con subtipos Nutrient, Note, Defoliation, Measurement, Pruning, Watering y StageChange.
- `NoteEvent` tiene `text` y `mediaUrls`. `PlantEvent.fecha` es `@CreationTimestamp LocalDate`: sin hora ni autor.

### Relación con `zonas-y-grid-plantas`

Ese cambio solo tiene `specs/` (sin proposal, design ni state) y no dice nada sobre qué pasa con las plantas al borrar una zona ni sobre plantas sin ubicar. Este cambio **lo complementa, no lo reemplaza**: va como delta spec con requisitos ADDED.

## Opciones

### Base: la bandeja

Derivarla en el cliente desde `usePlantas`: `plantas.filter(p => p.zonaId == null)`, expuesto como `sinUbicar` en el hook. Cero endpoints nuevos.

- A favor: simple y coherente con la opción A.
- En contra: depende de que `getPlantasBySala` no esté paginado y ya esté cargado (hoy se cumple). Un filtro `?sinZona=true` en el backend no hace falta por ahora.

### Extra 1: "Mover a zona ___" o "Dejar sin ubicar" al borrar

| Variante | Cómo | Evaluación |
|---|---|---|
| (a) Backend: `targetZonaId` opcional en `DELETE` | Una sola `@Transactional`. Validar que la zona destino sea de la misma sala y que tenga celdas libres suficientes. Conservar `(col, fila)` si está libre; si no, primeras celdas libres. Si no entran: 409 con mensaje claro. Regenerar `ubicacion` con `DtoMapper.generarUbicacion`. | ~200-250 líneas con tests. Atómico y correcto. |
| (b) Solo frontend: `updateUbicacion` por planta antes del delete | N llamadas | **Descartada**: no es atómica y deja estados parciales. |

Valor medio: sin esto, el default seguro es "sin ubicar" y se reasigna después. **Recomendación**: slice propio, después de la bandeja.

### Extra 2: historial de ubicación en el timeline

| Variante | Evaluación |
|---|---|
| (a) `NoteEvent` con texto "Quitada de Zona A (fila 2, col 3)" | Sin cambio de esquema y ya se ve en el timeline. Pero una nota de sistema no se distingue de una del usuario, no se puede filtrar y entra a la bitácora como nota del usuario. ~80-120 líneas. |
| (b) Subtipo nuevo `LocationChangeEvent` (`LOCATION_CHANGE`, desde/hacia zona, col y fila) | Semánticamente correcto. Requiere entidad, DTO, `DtoMapper`, UI de timeline y bitácora, schema Zod y tests. ~250+ líneas. |

Cualquiera de las dos tiene que escribirse en los **tres** caminos de escritura (borrado de zona, `updateUbicacion`, swap); si no, el historial miente. **Recomendación**: no meterlo en el slice 1; si se quiere historial, evaluar (b) como cambio propio.

### Extra 3: frontend

- Bloque "Sin ubicar (N)" con badge en la vista de sala (`UnifiedSalaView` o junto a ella en `SalaDetailPage`), visible solo si N > 0, con cada planta clickeable a `PlantDetailPage`. ~80-120 líneas.
- Filtro "Sin ubicar" en el listado de plantas (`SalaFilterPanel`), sobre `zonaId == null`. ~30-50 líneas.
- Asignar a una celda libre reutilizando `PlantSelectorInline`/`ZoneGrid` + `updateUbicacion`: botón "Asignar" por planta. ~60-100 líneas. **Drag & drop descartado**: no hay infraestructura de DnD y el costo es alto.

## Recomendación y slices

1. **Slice 1 (MVP, 1 PR, ~150-200 líneas)**: `deleteZona` resetea `ubicacion = ""` (+ test); `sinUbicar` en `usePlantas`; bloque "Sin ubicar (N)" con badge; filtro en el listado; asignar con el editor existente e invalidar queries; delta spec.
2. **Slice 2 (opcional, ~200-250)**: `DELETE` con `targetZonaId` + diálogo.
3. **Slice 3 (opcional, ~100-250)**: historial de ubicación (`NoteEvent` o subtipo tipado).

### Forecast de revisión

| Slice | Líneas estimadas | Riesgo con presupuesto de 400 |
|---|---:|---|
| 1 | 150-200 | Bajo |
| 2 | 200-250 | Bajo-Medio |
| 3 | 100-250 | Bajo-Medio |

Total ~450-650 líneas: si se hacen los tres, PRs encadenados. **Decisión pendiente antes de apply**: incluir o no los extras 1 y 2.

## Riesgos

- `ubicacion` vieja tras borrar una zona: `getByUbicacion` devuelve plantas fantasma. Se corrige en el slice 1.
- `usePlantas` tiene `staleTime` de 5 minutos: después de borrar o asignar hay que invalidar `["plantas","sala",id]` y `["zonas","sala",id]`, o la bandeja queda desactualizada.
- Extra 1: no hay relocalización masiva en el backend y la ocupación de celdas no tiene constraint único en la DB, solo un `exists` (posible race condition).
- Extra 2: si no cubre los tres caminos de escritura, el historial es engañoso.
- Sin verificar: si borrar una sala hace cascada sobre sus plantas.
