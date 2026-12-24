package DeltaFlores.web.service;

import DeltaFlores.web.dto.PlantaDto;
import DeltaFlores.web.dto.ZonaBatchItemDto;
import DeltaFlores.web.dto.ZonaDto;
import DeltaFlores.web.entities.Planta;
import DeltaFlores.web.entities.Sala;
import DeltaFlores.web.entities.TipoColaborador;
import DeltaFlores.web.entities.Zona;
import DeltaFlores.web.exception.ResourceNotFoundException;
import DeltaFlores.web.exception.ZonaSinCapacidadException;
import DeltaFlores.web.repository.PlantaRepository;
import DeltaFlores.web.repository.SalaRepository;
import DeltaFlores.web.repository.ZonaRepository;
import DeltaFlores.web.utils.DtoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Log4j2
public class ZonaService {

    private final ZonaRepository zonaRepository;
    private final SalaRepository salaRepository;
    private final PlantaRepository plantaRepository;
    private final SalaService salaService;

    @Transactional(readOnly = true)
    public List<ZonaDto> getZonasBySalaId(Long salaId) {
        log.info("Buscando zonas para sala ID: {}", salaId);
        Sala sala = salaRepository.findById(salaId)
                .orElseThrow(() -> new ResourceNotFoundException("Sala no encontrada con id: " + salaId));

        // Allow access to public salas without ownership check
        if (!sala.isPublic()) {
            salaService.checkAccess(sala);
        }

        List<Zona> zonas = zonaRepository.findBySalaIdOrderByPosicionXAscPosicionYAsc(salaId);
        return zonas.stream()
                .map(DtoMapper::zonaToZonaDto)
                .collect(Collectors.toList());
    }

    @Transactional
    public ZonaDto createZona(ZonaDto dto) {
        Sala sala = salaRepository.findById(dto.getSalaId())
                .orElseThrow(() -> new ResourceNotFoundException("Sala no encontrada con id: " + dto.getSalaId()));
        salaService.checkAccess(sala, TipoColaborador.EDITOR);

        // Auto-generate zone letter name
        String autoName = getNextZoneLetter(dto.getSalaId());
        dto.setNombre(autoName);

        Zona zona = DtoMapper.zonaDtoToZona(dto, null, sala);
        Zona savedZona = zonaRepository.save(zona);
        log.info("Zona {} creada con ID: {} para sala ID: {}", savedZona.getNombre(), savedZona.getId(), sala.getId());
        return DtoMapper.zonaToZonaDto(savedZona);
    }

    @Transactional
    public List<ZonaDto> createZonasBatch(Long salaId, List<ZonaBatchItemDto> items) {
        Sala sala = salaRepository.findById(salaId)
                .orElseThrow(() -> new ResourceNotFoundException("Sala no encontrada con id: " + salaId));
        salaService.checkAccess(sala, TipoColaborador.EDITOR);

        // Pre-compute all needed letters in one pass
        List<String> letters = getNextNZoneLetters(salaId, items.size());

        List<Zona> zonas = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            ZonaBatchItemDto item = items.get(i);
            Zona zona = new Zona();
            zona.setNombre(letters.get(i));
            zona.setPosicionX(item.getPosicionX());
            zona.setPosicionY(item.getPosicionY());
            zona.setColumnas(item.getColumnas());
            zona.setFilas(item.getFilas());
            zona.setSala(sala);
            zonas.add(zona);
        }

        List<Zona> saved = zonaRepository.saveAll(zonas);
        log.info("{} zonas creadas en batch para sala ID: {}", saved.size(), salaId);
        return saved.stream()
                .map(DtoMapper::zonaToZonaDto)
                .collect(Collectors.toList());
    }

    private List<String> getNextNZoneLetters(Long salaId, int count) {
        List<Zona> existing = zonaRepository.findBySalaId(salaId);
        Set<String> used = existing.stream()
                .map(Zona::getNombre)
                .filter(n -> n != null && n.matches("[A-Z]+"))
                .collect(Collectors.toSet());

        List<String> result = new ArrayList<>();
        String letter = "A";
        int found = 0;
        for (int i = 0; i < 702 && found < count; i++) {
            if (!used.contains(letter)) {
                result.add(letter);
                found++;
            }
            letter = incrementLetter(letter);
        }
        if (found < count) {
            throw new IllegalStateException("No hay suficientes letras disponibles para zonas");
        }
        return result;
    }

    @Transactional
    public ZonaDto updateZona(Long id, ZonaDto dto) {
        Zona existingZona = zonaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con id: " + id));
        salaService.checkAccess(existingZona.getSala(), TipoColaborador.EDITOR);

        existingZona.setNombre(dto.getNombre());
        existingZona.setPosicionX(dto.getPosicionX());
        existingZona.setPosicionY(dto.getPosicionY());
        existingZona.setColumnas(dto.getColumnas());
        existingZona.setFilas(dto.getFilas());

        Zona savedZona = zonaRepository.save(existingZona);
        log.info("Zona con ID: {} actualizada con éxito.", id);
        return DtoMapper.zonaToZonaDto(savedZona);
    }

    @Transactional
    public void deleteZona(Long id) {
        deleteZona(id, null);
    }

    /**
     * Deletes a zona. Without a target its plants become unplaced; with one they are all
     * moved there, or nothing changes if they do not fit.
     */
    @Transactional
    public void deleteZona(Long id, Long targetZonaId) {
        if (targetZonaId == null) {
            unplaceAndDelete(id);
        } else {
            relocateAndDelete(id, targetZonaId);
        }
        log.info("Zona con ID: {} eliminada con éxito.", id);
    }

    private void unplaceAndDelete(Long id) {
        Zona zona = zonaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con id: " + id));
        salaService.checkAccess(zona.getSala(), TipoColaborador.EDITOR);

        // Disassociate all plantas that reference this zona
        if (zona.getPlantas() != null && !zona.getPlantas().isEmpty()) {
            zona.getPlantas().forEach(planta -> {
                planta.setZona(null);
                planta.setColumnaEnZona(null);
                planta.setFilaEnZona(null);
            });
            plantaRepository.saveAll(zona.getPlantas());
        }

        zonaRepository.delete(zona);
    }

    private record Celda(Integer columna, Integer fila) {}

    private void relocateAndDelete(Long id, Long targetZonaId) {
        // Lock both rows in ascending id order so concurrent relocations cannot deadlock
        Zona first = lockZona(Math.min(id, targetZonaId));
        Zona second = id.equals(targetZonaId) ? first : lockZona(Math.max(id, targetZonaId));
        Zona origen = first.getId().equals(id) ? first : second;
        Zona target = first.getId().equals(targetZonaId) ? first : second;

        salaService.checkAccess(origen.getSala(), TipoColaborador.EDITOR);
        if (id.equals(targetZonaId)) {
            throw new IllegalArgumentException("La zona destino no puede ser la zona que se borra.");
        }
        if (!origen.getSala().getId().equals(target.getSala().getId())) {
            throw new IllegalArgumentException("La zona destino debe ser de la misma sala.");
        }
        salaService.checkAccess(target.getSala(), TipoColaborador.EDITOR);

        List<Planta> plantas = origen.getPlantas().stream()
                .sorted(Comparator
                        .comparing(Planta::getFilaEnZona, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Planta::getColumnaEnZona, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Planta::getId))
                .collect(Collectors.toList());

        // Free cells of the target, ordered by row then column
        Set<Celda> libres = new LinkedHashSet<>();
        for (int fila = 0; fila < target.getFilas(); fila++) {
            for (int columna = 0; columna < target.getColumnas(); columna++) {
                libres.add(new Celda(columna, fila));
            }
        }
        target.getPlantas().forEach(p -> libres.remove(new Celda(p.getColumnaEnZona(), p.getFilaEnZona())));

        // Checked before any mutation: there are no partial moves
        if (plantas.size() > libres.size()) {
            throw new ZonaSinCapacidadException(target.getNombre(), plantas.size(), libres.size(), targetZonaId);
        }

        // First pass: plants whose (columna, fila) is free in the target keep it
        List<Planta> sinCelda = new ArrayList<>();
        for (Planta planta : plantas) {
            Celda actual = new Celda(planta.getColumnaEnZona(), planta.getFilaEnZona());
            if (libres.remove(actual)) {
                moveTo(planta, target, actual);
            } else {
                sinCelda.add(planta);
            }
        }
        // Second pass: the rest take the first free cells
        Iterator<Celda> siguientes = libres.iterator();
        sinCelda.forEach(planta -> moveTo(planta, target, siguientes.next()));

        plantaRepository.saveAll(plantas);
        zonaRepository.delete(origen);
        log.info("{} plantas movidas de la zona {} a la zona {}", plantas.size(), id, targetZonaId);
    }

    private Zona lockZona(Long id) {
        return zonaRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con id: " + id));
    }

    private void moveTo(Planta planta, Zona target, Celda celda) {
        planta.setZona(target);
        planta.setColumnaEnZona(celda.columna());
        planta.setFilaEnZona(celda.fila());
        planta.setUbicacion(DtoMapper.derivarUbicacion(planta));
    }

    @Transactional(readOnly = true)
    public List<PlantaDto> getPlantasByZonaId(Long zonaId) {
        Zona zona = zonaRepository.findByIdWithPlantas(zonaId)
                .orElseThrow(() -> new ResourceNotFoundException("Zona no encontrada con id: " + zonaId));

        Sala sala = zona.getSala();

        // Allow access to public salas without ownership check
        if (!sala.isPublic()) {
            salaService.checkAccess(sala);
        }

        return zona.getPlantas().stream()
                .map(DtoMapper::plantaToPlantaDto)
                .collect(Collectors.toList());
    }

    private String getNextZoneLetter(Long salaId) {
        List<Zona> existingZonas = zonaRepository.findBySalaId(salaId);
        Set<String> usedNames = existingZonas.stream()
                .map(Zona::getNombre)
                .filter(name -> name != null && name.matches("[A-Z]+"))
                .collect(Collectors.toSet());

        String nextLetter = "A";
        for (int i = 0; i < 702; i++) { // A-Z then AA-ZZ
            if (!usedNames.contains(nextLetter)) {
                return nextLetter;
            }
            nextLetter = incrementLetter(nextLetter);
        }
        throw new IllegalStateException("No more zone letters available");
    }

    private String incrementLetter(String letter) {
        if (letter.isEmpty()) return "A";
        char lastChar = letter.charAt(letter.length() - 1);
        if (lastChar < 'Z') {
            return letter.substring(0, letter.length() - 1) + (char)(lastChar + 1);
        } else {
            if (letter.length() == 1) return "AA";
            char[] chars = letter.toCharArray();
            int carry = 1;
            for (int i = chars.length - 1; i >= 0 && carry > 0; i--) {
                chars[i] += carry;
                if (chars[i] > 'Z') {
                    chars[i] = 'A';
                    carry = 1;
                } else {
                    carry = 0;
                }
            }
            if (carry > 0) return "A" + new String(chars);
            return new String(chars);
        }
    }
}
