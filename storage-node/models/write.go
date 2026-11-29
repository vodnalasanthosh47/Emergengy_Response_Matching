package models

// Write modes, sent in the X-Write-Mode header.
const (
	ModeCAS       = "cas"       // insert/update/delete guarded by expectedVersion (on the primary)
	ModeReplicate = "replicate" // copy of the primary's result (on replicas)
	ModeRepair    = "repair"    // fix-up pushed by the Coordinator during recovery sync
)

// CASWrite is the body of a cas write. ExpectedVersion 0 means "create".
type CASWrite struct {
	Value           map[string]any `json:"value"`
	Indexes         map[string]any `json:"indexes"`
	ExpectedVersion int64          `json:"expectedVersion"`
	Deleted         bool           `json:"deleted"`
}

// RepairWrite is the body of a repair write. A nil Doc means "remove the record".
type RepairWrite struct {
	Doc             *Record `json:"doc"`
	ExpectedVersion int64   `json:"expectedVersion"`
}
