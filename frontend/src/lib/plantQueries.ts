import type { QueryClient } from "@tanstack/react-query";

/**
 * Query key prefixes that depend on where plants are located. Invalidated by
 * prefix because the keys mix number and string ids; only active queries refetch.
 */
const PLANT_LOCATION_QUERY_PREFIXES = [
  "plantas",
  "plantas-sala",
  "zonas",
  "salas",
  "planta",
  "plantEvents",
  "allEvents",
  "allEventsForMetrics",
  "favorites",
  "favoritePlantas",
  "publicPlantas",
] as const;

export function invalidatePlantLocationQueries(queryClient: QueryClient): Promise<void[]> {
  return Promise.all(
    PLANT_LOCATION_QUERY_PREFIXES.map((prefix) =>
      queryClient.invalidateQueries({ queryKey: [prefix] }),
    ),
  );
}
