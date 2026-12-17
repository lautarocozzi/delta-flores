import type { PlantaDto } from "@/interfaces/Planta";

type PlantLocationFields = Pick<PlantaDto, "zonaId" | "ubicacion">;

export const UNPLACED_LABEL = "Sin ubicar";

/** A plant is unplaced when it is not assigned to a zone cell. */
export function isUnplaced(plant: Pick<PlantaDto, "zonaId">): boolean {
  return plant.zonaId == null;
}

/**
 * Display text for a plant location. Unplaced plants always read "Sin ubicar",
 * never the stored (possibly legacy) free-text value.
 */
export function formatPlantLocation(plant: PlantLocationFields): string {
  return isUnplaced(plant) ? UNPLACED_LABEL : plant.ubicacion || UNPLACED_LABEL;
}
