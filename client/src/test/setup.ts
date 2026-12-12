import '@testing-library/jest-dom/vitest';
import { afterEach } from 'vitest';
import { cleanup, configure } from '@testing-library/react';

// waitFor / findBy* give up after 1 s by default. On a busy CI machine (the pipeline runs the
// Java and Go tests alongside) a screen change can take longer, which would fail a correct test.
configure({ asyncUtilTimeout: 10_000 });

afterEach(() => {
  cleanup();
  sessionStorage.clear();
});
