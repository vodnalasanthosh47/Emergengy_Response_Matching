package data

import "sort"

// homeCellField is the index that holds a resource's or organisation's routing token.
const homeCellField = "indexes.homeCell"

// queryShards returns the shards a query must ask. Normally every shard. But resources and
// organisations are sharded by homeCell, so a filter that pins homeCell (one value, or $in a
// list) can only match records on those cells' shards.
func queryShards(filter map[string]any, shardCount int) []int {
	cells, pinned := pinnedCells(filter[homeCellField])
	if !pinned {
		all := make([]int, shardCount)
		for i := range all {
			all[i] = i
		}
		return all
	}
	set := map[int]bool{}
	for _, c := range cells {
		set[shardOfToken(c, shardCount)] = true
	}
	out := []int{}
	for s := range set {
		out = append(out, s)
	}
	sort.Ints(out)
	return out
}

// pinnedCells reads "homeCell": "tdr1w" or "homeCell": {"$in": ["tdr1w", ...]}. Anything else
// (missing, other operators, non-strings) does not pin the shards.
func pinnedCells(v any) ([]string, bool) {
	switch v := v.(type) {
	case string:
		return []string{v}, true
	case map[string]any:
		list, ok := v["$in"].([]any)
		if !ok || len(v) != 1 {
			return nil, false
		}
		cells := []string{}
		for _, item := range list {
			s, ok := item.(string)
			if !ok {
				return nil, false
			}
			cells = append(cells, s)
		}
		return cells, true
	}
	return nil, false
}
