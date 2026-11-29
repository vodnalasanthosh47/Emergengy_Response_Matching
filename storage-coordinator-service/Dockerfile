# Build a static binary, then copy it into a minimal image with no shell.
FROM golang:1.27.4-alpine AS build
WORKDIR /src
COPY go.mod ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/coordinator .
# The state file's folder. The final image has no shell to create it, so it is made here and
# copied over owned by the nonroot user (UID 65532), who must be able to write to it.
RUN mkdir -p /out/data

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/coordinator /coordinator
COPY --from=build --chown=65532:65532 /out/data /data
# Mount a persistent volume here in Kubernetes, or every restart forgets lastAckTerm.
ENV STATE_FILE=/data/state.json
EXPOSE 8080
USER nonroot:nonroot
ENTRYPOINT ["/coordinator"]
