# Build a static binary, then copy it into a minimal image with no shell.
FROM golang:1.27.4-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/storage-node .

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/storage-node /storage-node
EXPOSE 8081
USER nonroot:nonroot
ENTRYPOINT ["/storage-node"]
