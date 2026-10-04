import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { ZONE_TYPES } from '../enums/ZoneTypes';
import type { ConsoleZoneModel } from '../models/ConsoleZoneModel';
import { getToolbarItems } from '../utils';

describe('database-authored Projects toolbar', () => {
  it('selects project actions by the database parent relationship', () => {
    const projectId = 'module-projects';
    const zones = [
      {
        zone_type_id: ZONE_TYPES.ZONE_NAV_1,
        console_zone_objects: [{ id: projectId, embedded_path: 'projects' }],
      },
      {
        zone_type_id: ZONE_TYPES.ZONE_TOOLBAR,
        console_zone_objects: [
          { id: 'create', parent_id: projectId, signal: 'onProjectsCreate' },
          { id: 'archive', parent_id: projectId, signal: 'onProjectsArchive' },
          { id: 'other', parent_id: 'module-other', signal: 'other' },
        ],
      },
    ] as ConsoleZoneModel[];

    expect(getToolbarItems(zones, 'projects', undefined, {})).toEqual([
      expect.objectContaining({ signal: 'onProjectsCreate' }),
      expect.objectContaining({ signal: 'onProjectsArchive' }),
    ]);
  });

  it('keeps project actions in the toolbar and removes the duplicate list', () => {
    const source = readFileSync(
      fileURLToPath(
        new URL(
          '../components/TemplatePages/everyarrow/Projects/ProjectList.tsx',
          import.meta.url
        )
      ),
      'utf8'
    );

    expect(source).toContain("useCustomEventListener('onProjectsCreate'");
    expect(source).toContain("useCustomEventListener('onProjectsArchive'");
    expect(source).not.toContain('All projects');
    expect(source).not.toContain('Show archived');
    expect(source).not.toContain('>Refresh<');
  });
});
