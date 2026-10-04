import { PipelineMetadataGroup } from "./PipelineMetadataGroup";

interface PipelineMetadataGroupView extends PipelineMetadataGroup {
  updated_at: Date | null;
  created_at: Date;
}


export default PipelineMetadataGroupView;