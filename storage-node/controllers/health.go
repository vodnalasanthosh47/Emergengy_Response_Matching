// Package controllers holds the HTTP handlers. They parse requests, call services and write JSON.
package controllers

import "net/http"

func Health(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
