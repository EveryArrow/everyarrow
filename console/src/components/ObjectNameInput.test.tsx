import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import ObjectNameInput from './ObjectNameInput';

describe('independent object-name input', () => {
  const rules = { min_length: 1, max_length: 8, allowed_characters: 'abc_', message: 'Letters and underscores only' };
  it('renders field-level feedback from descriptors', () => {
    const html = renderToStaticMarkup(<ObjectNameInput aria-label="Scope" value="a-b" rules={rules} readOnly />);
    expect(html).toContain('aria-invalid="true"');
    expect(html).toContain('role="alert"');
    expect(html).toContain(rules.message);
  });
  it('does not report a valid value as invalid', () => {
    const html = renderToStaticMarkup(<ObjectNameInput value="a_b" rules={rules} readOnly />);
    expect(html).toContain('aria-invalid="false"');
    expect(html).not.toContain('role="alert"');
  });
});
