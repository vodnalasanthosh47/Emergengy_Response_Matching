import type { ModeDto, RequestTypeDto } from '../api/dto';

export type RequestType = RequestTypeDto;
export type FulfilmentMode = ModeDto;

interface TypeInfo {
  label: string;
  mode: FulfilmentMode;
  /** Units a person may type in, in the order they are offered (the first is the default). */
  units: string[];
  /** Whole numbers only. */
  countable: boolean;
  /** Organisations can register stock of this type. */
  stockable: boolean;
  icon: string;
}

/** Mirrors the type table (SCHEMA.md, C7): the backend converts any of these units. */
export const REQUEST_TYPES: Record<RequestType, TypeInfo> = {
  WATER: { label: 'Water', mode: 'DELIVERY', units: ['L', 'mL'], countable: false, stockable: true, icon: 'droplet' },
  FOOD: { label: 'Food', mode: 'DELIVERY', units: ['kg', 'g'], countable: false, stockable: true, icon: 'bowl' },
  MEDICINE: { label: 'Medicine', mode: 'DELIVERY', units: ['units'], countable: true, stockable: true, icon: 'pill' },
  SHELTER: { label: 'Shelter', mode: 'DIRECT', units: ['beds'], countable: true, stockable: true, icon: 'home' },
  TRANSPORT: { label: 'Transport', mode: 'SERVICE', units: ['seats'], countable: true, stockable: false, icon: 'car' },
};

export const REQUEST_TYPE_LIST = Object.keys(REQUEST_TYPES) as RequestType[];
export const STOCK_TYPE_LIST = REQUEST_TYPE_LIST.filter((t) => REQUEST_TYPES[t].stockable);

/** What was asked for or stocked: the medicine's name for medicines, else the type ("Water"). */
export function itemLabel(type: RequestType, itemName?: string | null): string {
  return itemName || REQUEST_TYPES[type].label;
}

/** "20 L", "4 beds", "1 seat". */
export function formatQuantity(amount: number, unit: string): string {
  const n = Number.isInteger(amount) ? String(amount) : String(Math.round(amount * 1000) / 1000);
  const singular = amount === 1 && unit.endsWith('s') ? unit.slice(0, -1) : unit;
  return `${n} ${singular}`;
}

/** Checks a quantity before it is sent; returns an error message or null. */
export function quantityError(type: RequestType, value: string): string | null {
  const amount = Number(value);
  if (!value.trim() || Number.isNaN(amount)) return 'Enter a number';
  if (amount <= 0) return 'Enter an amount above 0';
  if (REQUEST_TYPES[type].countable && !Number.isInteger(amount)) return 'Enter a whole number';
  return null;
}
