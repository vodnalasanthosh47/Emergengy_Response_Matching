import type { MedicineDto } from '../api/dto';

export type Medicine = MedicineDto;

/**
 * Medicines whose name or category has every typed word ("para 500" → Paracetamol 500 mg ...),
 * names that start with the first word first. All of them, in list order, for an empty query.
 */
export function searchMedicines(all: Medicine[], query: string, limit = 30): Medicine[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  if (!words.length) return all.slice(0, limit);
  const hits = all.filter((m) => {
    const text = `${m.name} ${m.category}`.toLowerCase();
    return words.every((w) => text.includes(w));
  });
  const first = words[0]!;
  const starts = hits.filter((m) => m.name.toLowerCase().startsWith(first));
  const rest = hits.filter((m) => !m.name.toLowerCase().startsWith(first));
  return [...starts, ...rest].slice(0, limit);
}
