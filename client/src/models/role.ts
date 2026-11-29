import type { RoleDto } from '../api/dto';

export type Role = RoleDto;

export const ROLES: readonly Role[] = ['user', 'volunteer', 'organisation'];

interface RoleInfo {
  label: string;
  /** "a volunteer", "an organisation". */
  withArticle: string;
  title: string;
  description: string;
  icon: 'user' | 'bike' | 'warehouse';
  /** Where this role lands after signing in. */
  home: string;
}

export const ROLE_INFO: Record<Role, RoleInfo> = {
  user: { label: 'Person', withArticle: 'a person who needs help', title: 'I need help', description: 'Request water, food, medicine, shelter or a ride', icon: 'user', home: '/help' },
  volunteer: { label: 'Volunteer', withArticle: 'a volunteer', title: 'Volunteer', description: 'Pick up supplies and deliver them', icon: 'bike', home: '/volunteer' },
  organisation: { label: 'Organisation', withArticle: 'an organisation', title: 'Organisation', description: 'Share your stock and shelter space', icon: 'warehouse', home: '/org/inventory' },
};

export function isRole(value: unknown): value is Role {
  return typeof value === 'string' && (ROLES as readonly string[]).includes(value);
}
