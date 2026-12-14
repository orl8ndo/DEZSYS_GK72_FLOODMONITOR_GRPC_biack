# Flood Monitor — REST and gRPC

Spring Boot service for a simulated river-monitoring network. REST remains available for JSON/XML clients, and a versioned gRPC API offers unary station/history/alert requests plus server-streamed live measurements. Both interfaces use the same in-memory simulation and history.

## Build and run the server

Requirements: Java 17+ and the included Gradle wrapper.

```bash
./gradlew clean build
./gradlew bootRun
```

The REST API remains at `http://localhost:8080/api/v1`; Swagger UI is at `http://localhost:8080/swagger-ui/index.html`. The gRPC endpoint listens on `localhost:9090` by default. Configure the gRPC port with `GRPC_PORT=9191 ./gradlew bootRun`. Configure the simulation interval in milliseconds with `--args='--simulation.interval=2000'`; disable generation for inspection with `--args='--simulation.enabled=false'`.

## Run the Python client

In a second terminal, install the gRPC runtime and generate Python stubs from the same `.proto` contract:

```bash
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r client/requirements.txt
sh client/generate_stubs.sh
python client/flood_monitor_client.py stations
```

Examples:

```bash
python client/flood_monitor_client.py station 1
python client/flood_monitor_client.py latest 1
python client/flood_monitor_client.py measurements 1 --limit 20
python client/flood_monitor_client.py alerts --river Donau
python client/flood_monitor_client.py subscribe 1
```

Unary calls use a five-second deadline by default (`--timeout` changes it). Live subscriptions continue until Ctrl+C, or can use `--deadline 60`; Ctrl+C cancels only the client call. Set `FLOODMONITOR_HOST` and `FLOODMONITOR_PORT`, or pass `--host` and `--port` before the subcommand. The Python client calls gRPC directly; it does not call the REST API.

## Contract and documentation

- Contract: [`src/main/proto/flood_monitor.proto`](src/main/proto/flood_monitor.proto); Java message/service generation is part of Gradle `clean build`.
- gRPC setup, filters, status codes, streaming lifecycle, examples, architecture, and cheatsheet answers: [`docs/GRPC.md`](docs/GRPC.md).
- Previous REST exercise documentation: [`docs/ENTWICKLUNG.md`](docs/ENTWICKLUNG.md).

Generated Java sources live under Gradle's `build/` directory; generated Python stubs are created in `client/` by `generate_stubs.sh` and need not be committed.
