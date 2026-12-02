// Inventory (FR05–FR07): an organisation adds fixed and mobile resources, lists and filters them,
// deactivates and reactivates them, and moves a mobile one. Nobody else can touch them.
//
//   k6 run tests/k6/functional/inventory.test.js

import { check, group } from 'k6';
import { FUNCTIONAL_OPTIONS } from '../lib/config.js';
import { addResource, body, getResource, listResources, near, newPlace, register, updateResource } from '../lib/api.js';

export const options = FUNCTIONAL_OPTIONS;

export default function () {
  const place = newPlace();
  const org = register('organisation', place);
  const otherOrg = register('organisation', near(place, 0.02, 0));
  const user = register('user', near(place, 0.01, 0));

  let water = null;
  let truck = null;

  group('adding resources', () => {
    const res = addResource(org.token, { type: 'WATER', ...place, totalQuantity: 100, measuringMetric: 'L' });
    water = body(res) || {};
    check(res, {
      'fixed water: 201': (r) => r.status === 201,
      'all of it is available': () => water.quantityAvailable === 100,
      'it belongs to the organisation': () => water.provider_org_id === org.id,
      'it starts AVAILABLE': () => water.status === 'AVAILABLE',
    });

    const mobile = addResource(org.token, {
      type: 'FOOD', is_mobile: true, ...near(place, 0.005, 0.005), totalQuantity: 40, measuringMetric: 'kg',
    });
    truck = body(mobile) || {};
    check(mobile, { 'mobile food truck: 201': (r) => r.status === 201 && truck.is_mobile === true });
  });

  group('invalid resources are refused', () => {
    const cases = {
      'unknown type': { type: 'GOLD', ...place, totalQuantity: 1, measuringMetric: 'kg' },
      'zero quantity': { type: 'WATER', ...place, totalQuantity: 0, measuringMetric: 'L' },
      'no location': { type: 'WATER', totalQuantity: 5, measuringMetric: 'L' },
      'no unit': { type: 'WATER', ...place, totalQuantity: 5 },
    };
    for (const [name, fields] of Object.entries(cases)) {
      check(addResource(org.token, fields), { [`${name}: 400`]: (r) => r.status === 400 });
    }
  });

  group('listing and filtering', () => {
    const all = body(listResources(org.token)) || {};
    check(all, {
      'lists both resources': (l) => (l.resources || []).length === 2,
      'the list is complete (not partial)': (l) => l.partial === false,
    });
    const food = body(listResources(org.token, '?type=FOOD')) || {};
    check(food, { 'filter by type': (l) => (l.resources || []).length === 1 && l.resources[0].type === 'FOOD' });
    check(listResources(org.token, '?type=GOLD'), { 'unknown type filter: 400': (r) => r.status === 400 });
    check(getResource(org.token, water.resource_id), { 'GET one resource: 200': (r) => r.status === 200 });
  });

  group('deactivate and reactivate', () => {
    check(updateResource(org.token, water.resource_id, { active: false }), {
      'deactivated: INACTIVE': (r) => r.json('status') === 'INACTIVE',
    });
    const inactive = body(listResources(org.token, '?status=INACTIVE')) || {};
    check(inactive, { 'shows under status=INACTIVE': (l) => (l.resources || []).some((x) => x.resource_id === water.resource_id) });
    check(updateResource(org.token, water.resource_id, { active: true }), {
      'reactivated: AVAILABLE': (r) => r.json('status') === 'AVAILABLE',
    });
  });

  group('only mobile resources move', () => {
    const to = near(place, 0.03, 0.01);
    check(updateResource(org.token, truck.resource_id, to), {
      'truck moved: 200': (r) => r.status === 200,
      'new position saved': (r) => Math.abs(r.json('location.lat') - to.lat) < 1e-9,
    });
    check(updateResource(org.token, water.resource_id, to), { 'a fixed resource cannot move: 400': (r) => r.status === 400 });
  });

  group('nobody else can see or change them', () => {
    check(getResource(otherOrg.token, water.resource_id), { 'another organisation: 403': (r) => r.status === 403 });
    check(updateResource(otherOrg.token, water.resource_id, { active: false }), {
      'another organisation cannot deactivate: 403': (r) => r.status === 403,
    });
    check(listResources(user.token), { 'a user cannot list inventory: 403': (r) => r.status === 403 });
    check(getResource(org.token, 'resource:does-not-exist'), { 'unknown resource: 404': (r) => r.status === 404 });
  });
}
