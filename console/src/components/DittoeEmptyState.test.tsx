import { renderToStaticMarkup } from 'react-dom/server';
import { expect, it } from 'vitest';
import DittoeEmptyState from './DittoeEmptyState';

it('explains the canonical grammar and offers orchestration creation', () => {
  const markup = renderToStaticMarkup(<DittoeEmptyState onCreate={() => {}} />);
  expect(markup).toContain('E equals the sum of source FADS transferred through BAPPTE to target FADS');
  expect(markup).toContain('∑');
  expect(markup).toContain('>bappte</text>');
  expect(markup.match(/baseline-shift="sub"/g)).toHaveLength(2);
  expect(markup).toContain('File, API, Database, Stream');
  expect(markup).toContain('Begin, Acquire, Process, Package, Transmit, End');
  expect(markup).toContain('Create orchestration');
});
