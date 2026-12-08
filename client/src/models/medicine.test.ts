import { describe, expect, it } from 'vitest';
import { searchMedicines, type Medicine } from './medicine';
import { itemLabel } from './requestType';

const LIST: Medicine[] = [
  { id: 'ibuprofen-400-mg-tablet', name: 'Ibuprofen 400 mg tablet', category: 'Pain and fever' },
  { id: 'paracetamol-500-mg-tablet', name: 'Paracetamol 500 mg tablet', category: 'Pain and fever' },
  { id: 'paracetamol-125-mg-per-5-ml-syrup', name: 'Paracetamol 125 mg/5 mL syrup', category: 'Pain and fever' },
  { id: 'insulin-glargine-100-iu-per-ml-pen', name: 'Insulin glargine 100 IU/mL pen', category: 'Diabetes' },
];

describe('searchMedicines', () => {
  it('needs every typed word, in any case', () => {
    expect(searchMedicines(LIST, 'PARA syrup').map((m) => m.id)).toEqual(['paracetamol-125-mg-per-5-ml-syrup']);
    expect(searchMedicines(LIST, 'para 500').map((m) => m.id)).toEqual(['paracetamol-500-mg-tablet']);
  });

  it('matches the category too, and puts names starting with the first word first', () => {
    expect(searchMedicines(LIST, 'diabetes').map((m) => m.id)).toEqual(['insulin-glargine-100-iu-per-ml-pen']);
    expect(searchMedicines(LIST, 'pain')[0]!.id).toBe('ibuprofen-400-mg-tablet');
    expect(searchMedicines(LIST, 'tablet').map((m) => m.id)).toEqual(['ibuprofen-400-mg-tablet', 'paracetamol-500-mg-tablet']);
  });

  it('lists the start of the catalogue for an empty query', () => {
    expect(searchMedicines(LIST, '  ', 2)).toHaveLength(2);
  });
});

describe('itemLabel', () => {
  it("names the medicine, or else the type", () => {
    expect(itemLabel('MEDICINE', 'ORS sachet (WHO low-osmolarity)')).toBe('ORS sachet (WHO low-osmolarity)');
    expect(itemLabel('WATER', null)).toBe('Water');
  });
});
