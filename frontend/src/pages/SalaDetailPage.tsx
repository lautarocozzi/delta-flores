import { useState } from "react";
import { useParams, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { apiService } from "@/services/api";
import { useAuthContext } from "@/contexts/AuthContext";
import { SidebarProvider, SidebarTrigger } from "@/components/ui/sidebar";
import { AppSidebar } from "@/components/layouts/AppSidebar";
import { PlantCard } from "@/components/dashboard/PlantCard";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle, CardDescription } from "@/components/ui/card";
import { MapPin, Thermometer, Droplets, Sun, Plus, ArrowLeft, Leaf } from "lucide-react";
import { useRegistroEventoFormStore } from "@/stores/useRegistroEventoFormStore";
import { Carousel, CarouselContent, CarouselItem, CarouselNext, CarouselPrevious } from "@/components/ui/carousel";
import { UnifiedSalaView } from "@/components/sala/UnifiedSalaView";
import { ZonaGridModal } from "@/components/sala/ZonaGridModal";
import { usePlantas } from "@/hooks/usePlantas";
import { isUnplaced } from "@/lib/plantLocation";
import { badgeVariants } from "@/components/ui/badge";
import type { ZonaDto } from "@/interfaces/Planta";

export default function SalaDetailPage() {
    const { username, salaId } = useParams<{ username: string; salaId: string }>();
    const navigate = useNavigate();
    const { user } = useAuthContext();
    const { openMenuAndSelectTool } = useRegistroEventoFormStore();
    const salaIdNum = Number(salaId);
    const [selectedZonaId, setSelectedZonaId] = useState<number | null>(null);
    const [onlyUnplaced, setOnlyUnplaced] = useState(false);

    const { data: sala, isLoading: isLoadingSala } = useQuery({
        queryKey: ['sala', username, salaId],
        queryFn: () => apiService.getSalaByUsernameAndId(username!, salaIdNum),
        enabled: !!username && !!salaId,
    });

    // GET /api/users/:u/salas/:id does not expose the caller's collaborator role;
    // GET /api/salas does (tipoColaborador: "EDITOR" | "LECTURA" | null for owner).
    const { data: misSalas = [] } = useQuery({
        queryKey: ['salas'],
        queryFn: apiService.getSalas,
        staleTime: 1000 * 60 * 5,
    });
    const isEditorColaborador = misSalas.find((s) => s.id === salaIdNum)?.tipoColaborador === 'EDITOR';

    // User can edit if: owner, EDITOR collaborator, admin, or super admin
    const canEdit = sala && user && (
        sala.userId === user.id ||
        isEditorColaborador ||
        user.role === 'ROLE_ADMIN' ||
        user.role === 'ROLE_SUPER_ADMIN'
    );

    const { data: plantasEnSala = [], isLoading: isLoadingPlantas } = useQuery({
        queryKey: ['plantas-sala', salaId],
        queryFn: () => apiService.getPlantasBySala(salaIdNum),
        enabled: !!salaId,
    });

    // Zones for visual view
    const { data: zonas = [] } = useQuery<ZonaDto[]>({
        queryKey: ["zonas", "sala", salaIdNum],
        queryFn: () => apiService.getZonasBySala(salaIdNum),
        enabled: !!salaIdNum,
        staleTime: 1000 * 60 * 5,
    });

    // Plants by zone for visual view
    const { byZona } = usePlantas(salaIdNum);

    const sinUbicar = plantasEnSala.filter(isUnplaced);
    const plantasVisibles = onlyUnplaced && sinUbicar.length > 0 ? sinUbicar : plantasEnSala;

    const selectedZona = zonas.find(z => z.id === selectedZonaId) ?? null;

    const handleAddPlant = () => {
        // Pass salaId as context to preload in form
        openMenuAndSelectTool('nueva-planta');
        // TODO: Need to modify RegistroEventoForm to accept and pass contextSalaId
        // For now, user can manually select the sala from dropdown
    };

    if (isLoadingSala || isLoadingPlantas) {
        return (
            <SidebarProvider>
                <div className="min-h-screen w-full flex bg-background">
                    <AppSidebar />
                    <div className="flex-1 flex items-center justify-center">
                        <p className="text-muted-foreground">Cargando información de la sala...</p>
                    </div>
                </div>
            </SidebarProvider>
        );
    }

    if (!sala) {
        return (
            <SidebarProvider>
                <div className="min-h-screen w-full flex bg-background">
                    <AppSidebar />
                    <div className="flex-1 flex items-center justify-center flex-col gap-4">
                        <p className="text-destructive">Sala no encontrada</p>
                        <Button onClick={() => navigate('/dashboard')}>
                            <ArrowLeft className="mr-2" size={16} />
                            Volver al Dashboard
                        </Button>
                    </div>
                </div>
            </SidebarProvider>
        );
    }

    return (
        <>
        <SidebarProvider>
            <div className="min-h-screen w-full flex bg-background">
                <AppSidebar />
                <div className="flex-1 overflow-auto">
                    <header className="bg-card border-b border-border px-6 py-4 sticky top-0 z-40 shadow-sm">
                        <div className="flex items-center justify-between">
                            <div className="flex items-center gap-4">
                                <Button variant="ghost" size="icon" onClick={() => navigate('/dashboard')}>
                                    <ArrowLeft size={20} />
                                </Button>
                                <SidebarTrigger />
                                <div>
                                    <h1 className="text-2xl font-bold flex items-center gap-2">
                                        <MapPin className="text-primary" size={24} />
                                        {sala.nombre}
                                    </h1>
                                    <p className="text-sm text-muted-foreground">
                                        Detalles de sala y plantas asignadas
                                    </p>
                                </div>
                            </div>
                            {canEdit && (
                                <Button onClick={handleAddPlant}>
                                    <Plus className="mr-2" size={16} />
                                    Añadir Planta
                                </Button>
                            )}
                        </div>
                    </header>

                    <main className="p-6 space-y-6">
                        {/* Sala Information Card */}
                        <Card>
                            <CardHeader>
                                <CardTitle>Información de la Sala</CardTitle>
                                <CardDescription>Condiciones ambientales y configuración</CardDescription>
                            </CardHeader>
                            <CardContent>
                                <div className="grid grid-cols-1 md:grid-cols-3 gap-6">
                                    {/* Description */}
                                    <div className="md:col-span-3">
                                        <h3 className="text-sm font-semibold text-muted-foreground mb-1">Descripción</h3>
                                        <p className="text-foreground">
                                            {sala.descripcion || "Sin descripción disponible"}
                                        </p>
                                    </div>

                                    {/* Environmental Conditions */}
                                    <div className="flex items-center gap-3">
                                        <div className="p-3 bg-primary/10 rounded-lg">
                                            <Sun className="text-primary" size={24} />
                                        </div>
                                        <div>
                                            <p className="text-sm text-muted-foreground">Horas de Luz</p>
                                            <p className="text-lg font-semibold">{sala.horasLuz || "No configurado"}</p>
                                        </div>
                                    </div>

                                    <div className="flex items-center gap-3">
                                        <div className="p-3 bg-blue-500/10 rounded-lg">
                                            <Droplets className="text-blue-500" size={24} />
                                        </div>
                                        <div>
                                            <p className="text-sm text-muted-foreground">Humedad</p>
                                            <p className="text-lg font-semibold">{sala.humedad ? `${sala.humedad}%` : "No configurado"}</p>
                                        </div>
                                    </div>

                                    <div className="flex items-center gap-3">
                                        <div className="p-3 bg-orange-500/10 rounded-lg">
                                            <Thermometer className="text-orange-500" size={24} />
                                        </div>
                                        <div>
                                            <p className="text-sm text-muted-foreground">Temperatura</p>
                                            <p className="text-lg font-semibold">{sala.temperaturaAmbiente ? `${sala.temperaturaAmbiente}°C` : "No configurado"}</p>
                                        </div>
                                    </div>
                                </div>
                            </CardContent>
                        </Card>

                        {/* Zone Map */}
                        <UnifiedSalaView
                            zonas={zonas}
                            salaId={salaIdNum}
                            onZonaClick={(zonaId) => setSelectedZonaId(zonaId)}
                            canEdit={!!canEdit}
                        />

                        {/* Plants Section */}
                        <Card>
                            <CardHeader>
                                <div className="flex items-center justify-between">
                                    <div>
                                        <CardTitle className="flex items-center gap-2">
                                            <Leaf className="text-primary" size={20} />
                                            Plantas en esta Sala
                                        </CardTitle>
                                        <CardDescription>
                                            {plantasEnSala.length} {plantasEnSala.length === 1 ? 'planta asignada' : 'plantas asignadas'}
                                        </CardDescription>
                                    </div>
                                    {canEdit && (
                                        <Button variant="outline" onClick={handleAddPlant}>
                                            <Plus className="mr-2" size={16} />
                                            Nueva Planta
                                        </Button>
                                    )}
                                </div>
                            </CardHeader>
                            <CardContent>
                                {sinUbicar.length > 0 && (
                                    <div className="mb-4">
                                        <button
                                            type="button"
                                            aria-pressed={onlyUnplaced}
                                            onClick={() => setOnlyUnplaced((v) => !v)}
                                            className={badgeVariants({ variant: onlyUnplaced ? "default" : "outline" })}
                                        >
                                            Sin ubicar ({sinUbicar.length})
                                        </button>
                                    </div>
                                )}
                                {plantasVisibles.length === 0 ? (
                                    <div className="text-center py-8">
                                        <p className="text-muted-foreground mb-4">No hay plantas asignadas a esta sala aún.</p>
                                        {canEdit && (
                                            <Button onClick={handleAddPlant}>
                                                <Plus className="mr-2" size={16} />
                                                Añadir Primera Planta
                                            </Button>
                                        )}
                                    </div>
                                ) : (
                                    <div className="px-12">
                                        <Carousel opts={{ align: "start" }} className="w-full">
                                            <CarouselContent className="-ml-4">
                                                {plantasVisibles.map((planta) => (
                                                    <CarouselItem key={planta.id} className="pl-4 md:basis-1/2 lg:basis-1/3 xl:basis-1/4">
                                                        <div className="p-1">
                                                            <PlantCard
                                                                id={planta.id.toString()}
                                                                etiqueta={planta.nombre}
                                                                genetica={planta.cepaDto?.geneticaParental || 'Desconocida'}
                                                                stage={planta.etapa}
                                                                health={0}
                                                                fechaCreacion={planta.fechaCreacion}
                                                                tipoAmbiente={sala?.tipoAmbiente}
                                                                favoriteCount={(planta as any).favoriteCount}
                                                                userId={(planta as any).userId}
                                                            />
                                                        </div>
                                                    </CarouselItem>
                                                ))}
                                            </CarouselContent>
                                            <CarouselPrevious />
                                            <CarouselNext />
                                        </Carousel>
                                    </div>
                                )}
                            </CardContent>
                        </Card>
                    </main>
                </div>
            </div>
        </SidebarProvider>

        {/* ─── Zona Grid Modal ─────────────────────────── */}
        {selectedZona !== null && (
            <ZonaGridModal
                zona={selectedZona}
                plantas={byZona(selectedZonaId!)}
                open={selectedZonaId !== null}
                onClose={() => setSelectedZonaId(null)}
                salaId={salaIdNum}
                salaNombre={sala?.nombre ?? ""}
                zonas={zonas}
                allPlantasByZona={byZona}
            />
        )}
    </>
    );
}
