import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { MapPinOff } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import ZoneGrid from "@/components/plants/ZoneGrid";
import type { CellClickPayload } from "@/components/plants/ZoneGrid";
import { usePlantas } from "@/hooks/usePlantas";
import { useToast } from "@/hooks/use-toast";
import { apiService } from "@/services/api";
import { invalidatePlantLocationQueries } from "@/lib/plantQueries";
import type { PlantaDto, ZonaDto } from "@/interfaces/Planta";

interface UnplacedPlantsTrayProps {
  salaId: number;
  zonas: ZonaDto[];
  canEdit?: boolean;
}

function httpStatusOf(error: unknown): number | undefined {
  const e = error as { status?: number; response?: { status?: number } } | null;
  return e?.status ?? e?.response?.status;
}

export function UnplacedPlantsTray({ salaId, zonas, canEdit = false }: UnplacedPlantsTrayProps) {
  const { plantas, sinUbicar } = usePlantas(salaId);
  const { toast } = useToast();
  const queryClient = useQueryClient();
  const [assigningId, setAssigningId] = useState<number | null>(null);
  const [cell, setCell] = useState<CellClickPayload | null>(null);

  // Derived from the live list: if the plant stops being unplaced after a refetch, the dialog closes
  const assigning: PlantaDto | null = sinUbicar.find((p) => p.id === assigningId) ?? null;

  useEffect(() => {
    if (assigningId !== null && assigning === null) {
      setAssigningId(null);
      setCell(null);
    }
  }, [assigningId, assigning]);

  const occupiedCells = useMemo(() => {
    const map: Record<string, { plantaNombre: string; plantaId: number }> = {};
    for (const p of plantas) {
      if (p.zonaId != null && p.columnaEnZona != null && p.filaEnZona != null) {
        map[`${p.zonaId}-${p.columnaEnZona}-${p.filaEnZona}`] = { plantaNombre: p.nombre, plantaId: p.id };
      }
    }
    return map;
  }, [plantas]);

  const close = () => {
    setAssigningId(null);
    setCell(null);
  };

  const assignMutation = useMutation({
    mutationFn: ({ plantaId, target }: { plantaId: number; target: CellClickPayload }) =>
      apiService.updateUbicacion(plantaId, {
        zonaId: target.zonaId,
        columna: target.columna,
        fila: target.fila,
      }),
    onSuccess: (_data, { target }) => {
      toast({ title: "Planta ubicada", description: `Asignada a ${target.zonaNombre}.` });
      void invalidatePlantLocationQueries(queryClient);
      close();
    },
    onError: (error: unknown) => {
      void invalidatePlantLocationQueries(queryClient);
      setCell(null);
      if (httpStatusOf(error) === 409) {
        toast({ variant: "destructive", title: "Celda ocupada", description: "Elegí otra celda libre." });
        return;
      }
      const message = error instanceof Error ? error.message : "No se pudo asignar la ubicación.";
      toast({ variant: "destructive", title: "Error", description: message });
    },
  });

  if (sinUbicar.length === 0) return null;

  const showAssign = canEdit && zonas.length > 0;

  return (
    <div className="mt-4 w-full rounded-2xl border border-white/20 bg-white/5 backdrop-blur-xl p-6 shadow-2xl">
      <h3 className="flex items-center gap-2 text-sm font-medium text-muted-foreground mb-4">
        <MapPinOff size={16} />
        Sin ubicar ({sinUbicar.length})
      </h3>

      <ul className="divide-y divide-border/40">
        {sinUbicar.map((planta) => (
          <li key={planta.id} className="flex items-center justify-between gap-3 py-2">
            <Link to={`/plant/${planta.id}`} className="text-sm font-medium hover:underline truncate">
              {planta.nombre}
            </Link>
            {showAssign && (
              <Button
                size="sm"
                variant="outline"
                aria-label={`Asignar ${planta.nombre}`}
                onClick={() => setAssigningId(planta.id)}
              >
                Asignar
              </Button>
            )}
          </li>
        ))}
      </ul>

      <Dialog open={assigning !== null} onOpenChange={(open) => !open && close()}>
        <DialogContent className="sm:max-w-[800px] max-h-[90vh] overflow-y-auto">
          <DialogHeader>
            <DialogTitle>Asignar {assigning?.nombre}</DialogTitle>
            <DialogDescription>Hacé clic en una celda libre para ubicar la planta.</DialogDescription>
          </DialogHeader>

          <div className="max-h-[400px] overflow-auto rounded-lg border">
            <ZoneGrid
              zonas={zonas}
              occupiedCells={occupiedCells}
              onCellSelect={setCell}
              selectedCell={cell}
              editable
            />
          </div>

          <DialogFooter>
            <Button variant="outline" onClick={close} disabled={assignMutation.isPending}>
              Cancelar
            </Button>
            <Button
              disabled={!cell || assignMutation.isPending}
              onClick={() => assigning && cell && assignMutation.mutate({ plantaId: assigning.id, target: cell })}
            >
              Confirmar
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
