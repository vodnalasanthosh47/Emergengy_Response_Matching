import { http } from './http';
import type { MedicineDto } from './dto';

let medicines: Promise<MedicineDto[]> | null = null;

/** Resource Service: fixed lists the forms offer. Fetched once per page load. */
export const catalogueApi = {
  medicines: (): Promise<MedicineDto[]> => {
    medicines ??= http.get<MedicineDto[]>('/catalogue/medicines').catch((e: unknown) => {
      medicines = null; // let the next form try again
      throw e;
    });
    return medicines;
  },
};
