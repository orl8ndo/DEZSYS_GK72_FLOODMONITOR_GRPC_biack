package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.Status;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.MeasurementRepository;
import com.example.floodmonitor.repository.StationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Service
public class SimulationService {

    private static final String[] STATION_NAMES = {
        "Station Vienna", "Station Linz", "Station Salzburg",
        "Station Graz", "Station Innsbruck"
    };

    private static final String[] STATION_RIVERS = {
        "Donau", "Donau", "Salzach", "Mur", "Inn"
    };
    private static final double[][] LOCATIONS = {
        {48.2082, 16.3738}, {48.3069, 14.2858}, {47.8095, 13.0550},
        {47.0707, 15.4395}, {47.2692, 11.4041}
    };

    private final Random random = new Random();
    private final List<Consumer<Station>> measurementListeners = new CopyOnWriteArrayList<>();
    @Value("${simulation.enabled:true}")
    private boolean simulationEnabled;

    private final StationRepository stationRepository;
    private final MeasurementRepository measurementRepository;

    public SimulationService(StationRepository stationRepository,
                             MeasurementRepository measurementRepository) {
        this.stationRepository = stationRepository;
        this.measurementRepository = measurementRepository;
        List<Station> initialStations = generateStations();
        stationRepository.saveAll(initialStations);
        initialStations.forEach(station -> measurementRepository.initializeHistory(
                station.getId(), copyStation(station)));
    }

    private Station copyStation(Station station) {
        synchronized (station) {
            Station copy = new Station(
                    station.getId(),
                    station.getStationName(),
                    station.getTimestamp(),
                    station.getWaterLevel(),
                    station.getWaterTemperature(),
                    station.getUnit(),
                    station.getWaterflow(),
                    station.getDischarge(),
                    station.getBatteryLevel(),
                    station.getPrecipitation(),
                    station.getStatus(),
                    station.getWarningLevel()
            );
            copy.setAirTemperature(station.getAirTemperature());
            copy.setRiver(station.getRiver());
            copy.setLatitude(station.getLatitude());
            copy.setLongitude(station.getLongitude());
            copy.setNormalWaterLevel(station.getNormalWaterLevel());
            copy.setWarningWaterLevel(station.getWarningWaterLevel());
            copy.setCriticalWaterLevel(station.getCriticalWaterLevel());
            return copy;
        }
    }

    private void recordMeasurement(Station station) {
        Station snapshot;
        synchronized (station) {
            snapshot = copyStation(station);
        }
        measurementRepository.save(station.getId(), snapshot);
        for (Consumer<Station> listener : measurementListeners) {
            try {
                listener.accept(copyStation(snapshot));
            } catch (RuntimeException ignored) {
                // A failed subscriber must not interrupt measurement generation.
            }
        }
    }

    public void addMeasurementListener(Consumer<Station> listener) {
        measurementListeners.add(listener);
    }

    public void removeMeasurementListener(Consumer<Station> listener) {
        measurementListeners.remove(listener);
    }

    public List<Station> generateStations() {
        List<Station> stations = new ArrayList<>();
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        for (int i = 0; i < STATION_NAMES.length; i++) {
            Station station = new Station();

            station.setId(String.valueOf(i + 1));
            station.setStationName(STATION_NAMES[i]);
            station.setRiver(STATION_RIVERS[i]);
            station.setLatitude(LOCATIONS[i][0]);
            station.setLongitude(LOCATIONS[i][1]);
            station.setNormalWaterLevel(100.0);
            station.setWarningWaterLevel(350.0);
            station.setCriticalWaterLevel(450.0);
            station.setTimestamp(timestamp);

            station.setWaterLevel(
                    Math.round((0.5 + random.nextDouble() * 4.5) * 100.0) / 100.0
            );

            station.setWaterTemperature(
                    Math.round((4.0 + random.nextDouble() * 16.0) * 10.0) / 10.0
            );

            station.setAirTemperature(
                    Math.round((-5.0 + random.nextDouble() * 35.0) * 10.0) / 10.0
            );

            station.setUnit("m");

            station.setWaterflow(
                    Math.round(random.nextDouble() * 10.0 * 100.0) / 100.0
            );

            station.setDischarge(
                    Math.round(random.nextDouble() * 5.0 * 100.0) / 100.0
            );

            station.setBatteryLevel(
                    Math.round((70.0 + random.nextDouble() * 30.0) * 10.0) / 10.0
            );

            station.setPrecipitation(
                    Math.round(random.nextDouble() * 20.0 * 10.0) / 10.0
            );

            station.setStatus(Status.ACTIVE);

            updateWarningLevel(station);

            stations.add(station);
        }

        return stations;
    }

    @Scheduled(fixedRateString = "${simulation.interval:10000}")
    public List<Station> simulateStations() {
        if (!simulationEnabled) {
            return getAllStations();
        }

        return generateMeasurements();
    }

    public List<Station> generateMeasurements() {
        for (Station station : stationRepository.findAll()) {
            synchronized (station) {
                if (station.getStatus() == Status.INACTIVE
                        || station.getStatus() == Status.FAILED
                        || station.getStatus() == Status.MAINTENANCE) {
                    continue;
                }

                station.setTimestamp(
                        LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

                double batteryLevel = station.getBatteryLevel() - 0.1;
                batteryLevel = Math.max(0, Math.min(100, batteryLevel));
                station.setBatteryLevel(batteryLevel);

                if (batteryLevel < 10) {
                    station.setStatus(Status.MAINTENANCE);
                    updateWarningLevel(station);
                    recordMeasurement(station);
                    continue;
                }

                double waterLevel = station.getWaterLevel();
                waterLevel += (random.nextDouble() * 2 - 1) * 0.01;
                if (station.getPrecipitation() > 10) {
                    waterLevel += 0.05;
                }
                station.setPrecipitation(Math.max(0, Math.min(20,
                        station.getPrecipitation() + (random.nextDouble() * 2 - 1) * 0.5)));

                waterLevel = Math.max(0, waterLevel);
                station.setWaterLevel(waterLevel);
                station.setWaterflow(waterLevel * 2);
                station.setDischarge(station.getWaterflow());

                double waterTemperature = station.getWaterTemperature();
                waterTemperature += (random.nextDouble() * 2 - 1) * 0.01;
                station.setWaterTemperature(waterTemperature);

                double airTemperature = station.getAirTemperature();
                airTemperature += (random.nextDouble() * 2 - 1) * 0.1;
                station.setAirTemperature(airTemperature);

                updateWarningLevel(station);
                recordMeasurement(station);
            }
        }

        return getAllStations();
    }

    public List<Station> addStation(Station station) {
        if (station == null || station.getId() == null || station.getId().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Station and station ID are required");
        }
        synchronized (stationRepository) {
            if (getStationById(station.getId()).isPresent()) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Station " + station.getId() + " already exists");
            }
            updateWarningLevel(station);
            Station storedStation = copyStation(station);
            measurementRepository.initializeHistory(storedStation.getId(), copyStation(storedStation));
            stationRepository.saveIfAbsent(storedStation);
        }
        return getAllStations();
    }

    public Optional<Station> getStationById(String id) {
        return stationRepository.findById(id)
                .map(this::copyStation);
    }

    public Optional<List<Station>> getStationHistoricalData(String id) {
        return getStationHistoricalData(id, null, null, null);
    }

    public Optional<List<Station>> getStationHistoricalData(
            String id, String from, String to, Integer limit) {
        if (getStationById(id).isEmpty()) {
            return Optional.empty();
        }

        LocalDateTime fromTime = parseFilterTime(from);
        LocalDateTime toTime = parseFilterTime(to);
        if (fromTime != null && toTime != null && fromTime.isAfter(toTime)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be before or equal to 'to'");
        }
        if (limit != null && (limit < 1 || limit > MeasurementRepository.MAX_HISTORY_PER_STATION)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "'limit' must be between 1 and " + MeasurementRepository.MAX_HISTORY_PER_STATION
            );
        }

        List<Station> measurements = measurementRepository.findByStationId(id).orElse(List.of());
        List<Station> matchingMeasurements = measurements.stream()
                .filter(measurement -> {
                    LocalDateTime timestamp = parseFilterTime(measurement.getTimestamp());
                    return (fromTime == null || !timestamp.isBefore(fromTime))
                            && (toTime == null || !timestamp.isAfter(toTime));
                })
                .map(this::copyStation)
                .toList();

        if (limit != null && matchingMeasurements.size() > limit) {
            matchingMeasurements = matchingMeasurements.subList(
                    matchingMeasurements.size() - limit, matchingMeasurements.size());
        }
        return Optional.of(matchingMeasurements);
    }

    private LocalDateTime parseFilterTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return OffsetDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME)
                    .atZoneSameInstant(ZoneId.systemDefault())
                    .toLocalDateTime();
        } catch (DateTimeParseException offsetDateTimeException) {
            try {
                return LocalDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME);
            } catch (DateTimeParseException localDateTimeException) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Date-time filters must be ISO-8601 date-times",
                        localDateTimeException
                );
            }
        }
    }
    public Integer getStationsCount() {
        return stationRepository.count();
    }

    public int getStationAlertsCount() {
        return (int) getAllStations().stream()
                .filter(station -> station.getWarningLevel() == WarningLevel.WARNING
                        || station.getWarningLevel() == WarningLevel.CRITICAL)
                .count();
    }

    public List<Station> getAllStations() {
        return stationRepository.findAll().stream().map(this::copyStation).toList();
    }

    public List<Station> getStations(String river, Boolean isActive, WarningLevel warningLevel) {
        return getAllStations().stream()
                .filter(station -> river == null || river.isBlank()
                        || (station.getRiver() != null && station.getRiver().equalsIgnoreCase(river)))
                .filter(station -> isActive == null
                        || (station.getStatus() == Status.ACTIVE) == isActive)
                .filter(station -> warningLevel == null || station.getWarningLevel() == warningLevel)
                .toList();
    }

    public void updateWarningLevel(Station station) {
        WarningLevel warningLevel = WarningLevel.NORMAL;

        double criticalThreshold = station.getCriticalWaterLevel() / 100.0;
        double warningThreshold = station.getWarningWaterLevel() / 100.0;
        if (station.getWaterLevel() >= criticalThreshold) {
            warningLevel = WarningLevel.CRITICAL;
        } else if (station.getWaterLevel() >= warningThreshold) {
            warningLevel = WarningLevel.WARNING;
        }

        station.setWarningLevel(warningLevel);
    }
}