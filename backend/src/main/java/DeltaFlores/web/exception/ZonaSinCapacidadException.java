package DeltaFlores.web.exception;

import lombok.Getter;

/** The target zona does not have enough free cells for the plants being relocated. */
@Getter
public class ZonaSinCapacidadException extends RuntimeException {

    private final int plantasAMover;
    private final int celdasLibres;
    private final Long targetZonaId;

    public ZonaSinCapacidadException(String zonaNombre, int plantasAMover, int celdasLibres, Long targetZonaId) {
        super("La zona " + zonaNombre + " tiene " + celdasLibres + " celdas libres y hay "
                + plantasAMover + " plantas para mover.");
        this.plantasAMover = plantasAMover;
        this.celdasLibres = celdasLibres;
        this.targetZonaId = targetZonaId;
    }
}
