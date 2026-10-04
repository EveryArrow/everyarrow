import { BehaviorType } from './BehaviorType';
import { StageType } from './StageType';

export interface Behavior {
  name: string
  description: string
  behaviorType: BehaviorType
  properties: Record<string, string>
  stage?: StageType
  order?: number
  isActive?: boolean
}

