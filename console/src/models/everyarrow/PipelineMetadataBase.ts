import { Behavior } from './Bahavior';

export interface PipelineMetadataBase {
  /**
   * The UUID associated with this Pipeline Metadata.
   */
  id: string;

  /**
   * This is a collection of name value pairs that can be used as a grabbag to
   * store different properties.
   */
  globalProperties: Record<string, string>;

  /**
   * Behaviors represent one of 18 known types of activities they may exist within a custom pipeline.
   */
  behaviors: Behavior[];

  /**
   * A short name for the schema.
   */
  shortName: string;

  /**
   * Description about the schema.
   */
  description: string;

  /**
   * Represents the date it was created.
   */
  createDate: Date | null;

  /**
   * Represents the actor who created it.
   */
  createdBy: string | null;

  /**
   * Represents the actor who last updated it.
   */
  lastUpdatedBy: string | null;

  /**
   * Represents the date it was last updated.
   */
  lastUpdatedDate: Date | null;
}
