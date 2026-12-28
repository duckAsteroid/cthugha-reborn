export type NodeType = 'CONTAINER' | 'DOUBLE' | 'INTEGER' | 'LONG' | 'BOOLEAN' | 'ENUM' | 'ACTION' | 'STRING';

export interface EnumChapter {
  name: string;
  start: number;
  end: number;
}

export interface EnumOption {
  label: string;
  preview?: string;
  group?: string;
  tags?: string[];
  duration?: number;
  chapters?: EnumChapter[];
}

export interface ContainerNode {
  name: string;
  type: 'CONTAINER';
  children: ParamNode[];
  uiHints?: Record<string, string>;
  description?: string;
}

export interface AnimationInfo {
  script: string;
  enabled: boolean;
  compileError?: string;
}

export interface TriggerInfo {
  name: string;
  condition: string;
  cooldown: number;
  enabled: boolean;
  status: string;
  compileError?: string;
  /** Present only when the target is a settable leaf, not an Action. */
  value?: string;
}

export interface LeafNode {
  name: string;
  type: Exclude<NodeType, 'CONTAINER' | 'ACTION'>;
  value: number;
  min: number;
  max: number;
  controlled: boolean;
  uiHints?: Record<string, string>;
  options?: EnumOption[];
  description?: string;
  animation?: AnimationInfo;
  /** false when the server excludes this param from animation (e.g. a disruptive "picker" enum). Absent means true. */
  animatable?: boolean;
  triggers?: TriggerInfo[];
}

export interface ActionNode {
  name: string;
  type: 'ACTION';
  uiHints?: Record<string, string>;
  description?: string;
  triggers?: TriggerInfo[];
}

export interface StringNode {
  name: string;
  type: 'STRING';
  value: string;
  uiHints?: Record<string, string>;
  description?: string;
}

export interface StringPatchResult extends StringNode {
  compileError?: string;
}

export type ParamNode = ContainerNode | LeafNode | ActionNode | StringNode;

export interface SSEParamChangedEvent {
  path: string;
  value: number;
  controlled: boolean;
}

export interface ServerInfo {
  version: string;
  libraryManagerEnabled: boolean;
}

export interface VideoChapter {
  name: string;
  start: number;
  end: number;
}

export interface VideoEntry {
  file: string;
  title: string;
  source: string;
  license: string;
  tags: string[];
  durationSeconds: number | null;
  chapters?: VideoChapter[];
  defaultChapter: string | null;
}

export interface ImageEntry {
  file: string;
  title: string;
  source: string | null;
  license: string | null;
  tags: string[];
}

/** One node in the parameter reference (`GET /api/v1/reference`). */
export interface ReferenceEntry {
  path: string;
  type: string;
  min?: number;
  max?: number;
  default?: number;
  scale?: string;
  options?: string[];
  animatable?: boolean;
  persisted?: boolean;
  keys?: string[];
  description?: string;
  // Live state, only with ?live=true
  value?: number | string;
  controlled?: boolean;
}

export interface ReferenceStep {
  op: 'set' | 'run';
  path: string;
  value?: string;
}

export interface ReferenceOption {
  index: number;
  name: string;
  label: string;
  instanceName: string;
  description?: string;
  entries: ReferenceEntry[];
}

export interface ReferenceTemplate {
  kind: string;
  title: string;
  description?: string;
  parents: string[];
  naming: string;
  create: ReferenceStep[];
  remove: ReferenceStep[] | string;
  options: ReferenceOption[];
}

export interface ParamReference {
  entries: ReferenceEntry[];
  templates: ReferenceTemplate[];
}
