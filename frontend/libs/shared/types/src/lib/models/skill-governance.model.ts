export type ScopeLevel = 'COMPANY' | 'PROJECT' | 'PERSONAL';

export interface TeamDto {
  id: string;
  name: string;
  description: string | null;
  memberCount: number;
  createdAt: string;
}

export interface TeamMemberDto {
  userId: string;
  username: string;
  displayName: string;
  email: string | null;
  jobTitle: string | null;
  avatarColor: string | null;
}

export interface CreateTeamRequest {
  name: string;
  description?: string;
}

export interface CategoryDto {
  id: string;
  key: string;
  label: string;
  ownerTeamId: string | null;
  ownerTeamName: string | null;
  sortOrder: number;
  chip: boolean;
}

export interface CreateCategoryRequest {
  key: string;
  label: string;
  ownerTeamId?: string | null;
  sortOrder?: number;
  chip?: boolean;
}

export interface ScopeDto {
  id: string;
  level: ScopeLevel;
  key: string;
  name: string;
  mcpPath: string;
  projectId: string | null;
  ownerUserId: string | null;
}

export interface MeDto {
  userId: string;
  tenantId: string;
  username: string;
  displayName: string;
  email: string | null;
  jobTitle: string | null;
  avatarColor: string | null;
  roles: string[];
  teams: TeamDto[];
  scopes: ScopeDto[];
}

// ---------------------------------------------------------------------------
// Skill Catalog
// ---------------------------------------------------------------------------

export interface SkillCardDto {
  id: string;
  name: string;
  title: string;
  description: string | null;
  category: string;
  categoryLabel: string;
  scopeLevel: ScopeLevel;
  scopeKey: string;
  scopeName: string;
  ownerTeamId: string | null;
  ownerTeamName: string | null;
  latestVersion: string | null;
  status: string;
  verified: boolean;
  locked: boolean;
  qualityScore: number;
  ratingAvg: number;
  ratingCount: number;
  activations: number;
  likeCount: number;
  likedByMe: boolean;
  watchedByMe: boolean;
  platforms: string[];
  roles: string[];
  updatedAt: string;
}

export interface SkillPageDto {
  items: SkillCardDto[];
  total: number;
  page: number;
  size: number;
  sort: string;
}

export interface CategoryCountDto {
  key: string;
  label: string;
  count: number;
  chip: boolean;
}

export interface FacetsDto {
  total: number;
  categories: CategoryCountDto[];
}

export interface TrendDto {
  skillId: string;
  name: string;
  title: string;
  growthPercent: number;
}

export interface VersionSummaryDto {
  id: string;
  version: string;
  versionNumber: number;
  channel: string;
  state: string;
  title: string;
  description: string | null;
  changelog: string | null;
  contentSha256: string | null;
  securityScore: number;
  securityFindings: string | null;
  platforms: string[];
  publishedAt: string;
  publishedBy: string | null;
}

export interface FileDto {
  id: string;
  path: string;
  mediaType: string | null;
  description: string | null;
  sizeBytes: number;
}

export interface FileContentDto {
  path: string;
  mediaType: string | null;
  content: string;
}

export interface DiffLineDto {
  type: 'CONTEXT' | 'ADDED' | 'REMOVED';
  oldLine: number | null;
  newLine: number | null;
  text: string;
}

export interface SkillFileDiffDto {
  path: string;
  status: string;
  lines: DiffLineDto[];
}

export interface DiffDto {
  from: string;
  to: string;
  files: SkillFileDiffDto[];
}

export interface CommentDto {
  id: string;
  userId: string;
  authorName: string;
  authorAvatarColor: string | null;
  content: string;
  createdAt: string;
}

export interface RatingDto {
  id: string;
  stars: number;
  comment: string | null;
  author: string;
  team: string | null;
  version: string | null;
  createdAt: string;
  mine: boolean;
}

export interface RatingPageDto {
  items: RatingDto[];
  total: number;
}

export interface RatingSummaryDto {
  average: number;
  count: number;
  pct5: number;
  pct4: number;
  pct3: number;
  pct2OrLess: number;
  featured: RatingDto | null;
}

export interface RateRequest {
  stars: number;
  comment?: string;
  anonymous: boolean;
  version?: string;
}

export interface SkillDetailDto {
  id: string;
  name: string;
  title: string;
  description: string | null;
  contentMarkdown: string;
  category: string;
  categoryLabel: string;
  categoryId: string;
  scopeId: string;
  scopeLevel: ScopeLevel;
  scopeKey: string;
  scopeName: string;
  ownerTeamId: string | null;
  ownerTeamName: string | null;
  status: string;
  verified: boolean;
  locked: boolean;
  qualityScore: number;
  ratingAvg: number;
  ratingCount: number;
  likeCount: number;
  likedByMe: boolean;
  watchedByMe: boolean;
  selectedVersion: string;
  versions: VersionSummaryDto[];
  files: FileContentDto[];
  platforms: string[];
  roles: string[];
  createdAt: string;
  updatedAt: string;
}

export interface SkillFileInput {
  fileName: string;
  fileDescription?: string;
  fileContent: string;
}

export interface CreateSkillRequest {
  categoryId: string;
  scopeId?: string;
  name: string;
  title?: string;
  description?: string;
  contentMarkdown: string;
  files?: SkillFileInput[];
}

/** Published at once (personal scope) or waiting for a second person as a submission (shared scope). */
export interface SkillPublicationDto {
  name: string;
  published: boolean;
  skillId: string | null;
  submissionId: string | null;
  submissionKey: string | null;
  submissionState: string | null;
}

export interface SkillDraftRequest {
  titleHint?: string;
  rawNotes: string;
  formatStyle?: string;
}

export interface SkillDraftFileResponse {
  fileName: string;
  fileDescription: string;
  fileContent: string;
}

export interface SkillDraftResponse {
  title: string;
  description: string;
  contentMarkdown: string;
  files: SkillDraftFileResponse[];
}

export interface WeeklyPointDto {
  weekStart: string;
  activations: number;
  installs: number;
}

export interface UsageSeriesDto {
  totalActivations: number;
  weekly: WeeklyPointDto[];
}

export interface SearchIndexStatusDto {
  modelKey: string;
  totalPublishedVersions: number;
  indexedVersions: number;
}

// ---------------------------------------------------------------------------
// Personal Skills
// ---------------------------------------------------------------------------

export interface ChatHistoryEntry {
  role: string;
  content: string;
}

export interface ChatMessageRequest {
  message: string;
  history: ChatHistoryEntry[];
}

export interface PersonalSkillDraftDto {
  name: string;
  description: string;
  triggerContext: string;
  contentMarkdown: string;
}

export interface ChatMessageResponse {
  reply: string;
  skillComplete: boolean;
  draft: PersonalSkillDraftDto | null;
}

export interface SavePersonalSkillRequest {
  name: string;
  description: string;
  triggerContext?: string;
  contentMarkdown: string;
}

export interface PersonalSkillResponse {
  id: string;
  name: string;
  description: string;
  triggerContext: string | null;
  contentMarkdown: string;
  publishedCategoryName: string | null;
  publishedCategoryId: string | null;
  publishedSkillSlug: string | null;
  submissionId: string | null;
  currentVersionNumber: number;
  activeVersionNumber: number | null;
  latestVersionNumber: number;
  createdAt: string;
  updatedAt: string;
}

export interface PersonalSkillVersionResponse {
  id: string;
  personalSkillId: string;
  versionNumber: number;
  name: string;
  description: string;
  triggerContext: string | null;
  contentMarkdown: string;
  isActive: boolean;
  isLatest: boolean;
  createdAt: string;
}

export interface PublishToTeamRequest {
  categoryId: string;
  scopeId?: string;
  slug: string;
  title: string;
  description: string;
}

export interface SkillAuditResponse {
  score: number;
  status: string;
  findings: string[];
  improvedContentMarkdown: string | null;
}

export interface SkillTestResponse {
  simulatedOutput: string;
  triggerDetected: boolean;
  formatCompliant: boolean;
  complianceScore: number;
  notes: string[];
}

export interface BenchmarkTestCaseResult {
  scenarioTitle: string;
  testPrompt: string;
  triggerDetected: boolean;
  formatCompliant: boolean;
  score: number;
  simulatedOutput: string;
  note: string;
}

export interface SkillBenchmarkResponse {
  overallScore: number;
  triggerAccuracyRate: number;
  formatComplianceScore: number;
  tokenEfficiencyRating: string;
  estimatedTokenConsumption: number;
  testResults: BenchmarkTestCaseResult[];
  recommendations: string[];
}

// ---------------------------------------------------------------------------
// Discover GitHub / GitLab Repos
// ---------------------------------------------------------------------------

export interface AddRepoRequest {
  fullName: string;
  displayName: string;
  description?: string;
}

export interface DiscoverRepoResponse {
  id: string;
  fullName: string;
  displayName: string;
  description: string | null;
  curated: boolean;
  isFavorite: boolean;
}

export interface RemoteSkillResponse {
  path: string;
  name: string;
  isFavorite: boolean;
}

export interface FavoriteSkillResponse {
  id: string;
  repoId: string;
  skillPath: string;
  title: string;
}

export interface ImportSkillRequest {
  repoId: string;
  skillPath: string;
  categoryId: string;
  scopeId?: string;
}

// ---------------------------------------------------------------------------
// Eval Lab
// ---------------------------------------------------------------------------

export type EvalProvider = 'SCRIPT' | 'ANTHROPIC' | 'OPENAI';

export interface EvalModelRef {
  provider: EvalProvider;
  model: string;
  label?: string;
}

export interface SkillVariant {
  label: string;
  markdown: string;
}

export interface EvalCaseDef {
  name: string;
  prompt: string;
  mustContain?: string[];
  mustNotContain?: string[];
}

export interface EvalRunRequest {
  skills: SkillVariant[];
  models: EvalModelRef[];
  cases: EvalCaseDef[];
}

export interface EvalCellResult {
  skill: string;
  provider: EvalProvider;
  model: string;
  caseName: string;
  passed: boolean;
  failedChecks: string[];
  output: string | null;
  latencyMs: number;
  error: string | null;
}

export interface EvalSummary {
  skill: string;
  provider: EvalProvider;
  model: string;
  passed: number;
  total: number;
  passRate: number;
  avgLatencyMs: number;
}

export interface EvalRunResponse {
  cells: EvalCellResult[];
  summary: EvalSummary[];
}

export interface EvalRunListItem {
  id: string;
  createdAt: string;
  summary: EvalSummary[];
}

// ---------------------------------------------------------------------------
// Rule Proposals
// ---------------------------------------------------------------------------

export interface RuleProposalResponse {
  id: string;
  sourceSystem: string;
  sourceId: string;
  targetTeamId: string | null;
  targetTeamName: string | null;
  targetCategoryId: string | null;
  title: string;
  description: string | null;
  contentMarkdown: string;
  suggestedSlug: string | null;
  state: 'OPEN' | 'ACCEPTED' | 'DISMISSED';
  dismissedReason: string | null;
  acceptedSkillId: string | null;
  acceptedSubmissionId: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface AcceptProposalRequest {
  categoryId?: string;
  scopeId?: string;
  slug?: string;
  title?: string;
  description?: string;
  expectedVersion?: number;
}

export interface DismissProposalRequest {
  reason: string;
  expectedVersion?: number;
}

// ---------------------------------------------------------------------------
// Governance Submissions, Quality Pipeline & Releases
// ---------------------------------------------------------------------------

export type SubmissionKind = 'NEW' | 'UPDATE' | 'PROMOTE' | 'DEPRECATE';
export type SubmissionState =
  | 'DRAFT'
  | 'CHECKING'
  | 'CHANGES_REQUESTED'
  | 'IN_REVIEW'
  | 'APPROVED'
  | 'MERGED'
  | 'REJECTED'
  | 'WITHDRAWN';
export type ApprovalBasis = 'CURATOR' | 'MAINTAINER' | 'SECURITY_CHAMPION' | 'OWNER';
export type CheckStage = 'VALIDATE' | 'SECURITY' | 'LICENSE' | 'AI_REVIEW' | 'SEMVER' | 'DUPLICATES';
export type CheckStatus = 'PENDING' | 'RUNNING' | 'PASSED' | 'FAILED' | 'UNAVAILABLE' | 'SKIPPED';
export type FindingSeverity = 'INFO' | 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type TrafficLight = 'GREEN' | 'YELLOW' | 'RED';

export interface SubmissionFileDto {
  path: string;
  content: string;
  sizeBytes: number;
}

export interface SubmissionDto {
  id: string;
  key: string;
  kind: SubmissionKind;
  skillName: string;
  targetScopeId: string;
  categoryId: string | null;
  baseVersionId: string | null;
  proposedVersion: string;
  state: SubmissionState;
  authorId: string;
  authorName: string;
  createdAt: string;
  submittedAt: string | null;
  decidedAt: string | null;
  mrBranch: string | null;
  mrIid: number | null;
  mrWebUrl: string | null;
  mrState: string | null;
  pipelineStatus: string | null;
  files: SubmissionFileDto[];
}

export interface CreateSubmissionRequest {
  kind: SubmissionKind;
  skillName: string;
  targetScopeId: string;
  categoryId?: string | null;
  baseVersionId?: string | null;
  proposedVersion: string;
  files?: Record<string, string>;
}

export interface ApprovalDto {
  id: string;
  userId: string;
  userDisplayName: string;
  basis: ApprovalBasis;
  decision: string;
  comment: string | null;
  createdAt: string;
}

export interface ApprovalStatusDto {
  submissionState: SubmissionState;
  approvals: ApprovalDto[];
  remainingRequired: ApprovalBasis[];
  requiresSecurityChampion: boolean;
  canApprove: boolean;
}

export interface ApprovalDecisionRequest {
  decision: 'APPROVE' | 'REQUEST_CHANGES' | 'REJECT';
  basis?: ApprovalBasis;
  comment?: string;
}

export interface ReviewCommentDto {
  id: string;
  submissionId: string;
  userId: string;
  userDisplayName: string;
  path: string;
  line: number | null;
  text: string;
  resolved: boolean;
  createdAt: string;
}

export interface CreateReviewCommentRequest {
  path: string;
  line?: number | null;
  text: string;
}

export interface SubmissionFileDiffDto {
  path: string;
  status: string;
  unifiedDiff: string;
  lines: DiffLineDto[];
}

export interface SubmissionDiffDto {
  files: SubmissionFileDiffDto[];
}

export interface CheckFindingDto {
  id: string;
  severity: FindingSeverity;
  blocking: boolean;
  path: string | null;
  line: number | null;
  rule: string;
  message: string;
  suggestion: string | null;
  relatedSkill: string | null;
}

export interface CheckRunDto {
  id: string;
  submissionId: string;
  stage: CheckStage;
  status: CheckStatus;
  startedAt: string | null;
  finishedAt: string | null;
  findings: CheckFindingDto[];
}

export interface QualityScoreDto {
  score: number;
  light: TrafficLight;
  blockingCount: number;
  findingCount: number;
}

export interface LiveValidationDto {
  valid: boolean;
  findings: CheckFindingDto[];
  score: QualityScoreDto;
}

export interface DraftSkillRequest {
  name: string;
  role: string;
  category: string;
  description: string;
  example?: string;
}

export interface DraftSkillResponse {
  skillMd: string;
  changelog: string;
}

export interface EvalAttestationResponse {
  datasetVersion: string;
  passed: boolean;
  contentSha256: string;
  recordedAt: string;
}

export interface ImpactAnalysisDto {
  versionId: string;
  skillName: string;
  version: string;
  totalInstallations: number;
  exactPins: number;
  rangePins: number;
  installationsByScope: Record<string, number>;
  recentActivations7Days: number;
}

export interface PublishResultDto {
  versionId: string;
  skillId: string;
  version: string;
  sha256: string;
  tprItemId: string | null;
  tprVersionId: string | null;
}

// ---------------------------------------------------------------------------
// Installations, Manifest & Context Budget
// ---------------------------------------------------------------------------

export interface InstalledSkillDto {
  id: string;
  skillId: string;
  skillName: string;
  category: string;
  versionRange: string;
  resolvedVersion: string;
  channel: string;
  isRevoked: boolean;
  fixedByVersion: string | null;
  hasUpdate: boolean;
  latestCompatibleVersion: string | null;
  installedAt: string;
  source: string;
}

export interface SkillUpdateItemDto {
  installationId: string;
  skillId: string;
  skillName: string;
  currentVersion: string;
  latestVersion: string;
  updateType: string;
  isRevoked: boolean;
  fixedByVersion: string | null;
}

export interface ProjectUpdatesDto {
  totalInstalled: number;
  updatesAvailable: number;
  revokedCount: number;
  items: SkillUpdateItemDto[];
}

export interface ManifestPreviewDto {
  kanonYaml: string;
  lockYaml: string;
}

export interface SkillBudgetItemDto {
  skillName: string;
  version: string;
  descriptionLength: number;
  estimatedTokens: number;
}

export interface ContextBudgetDto {
  skillCount: number;
  totalEstimatedTokens: number;
  limitTokens: number;
  overBudget: boolean;
  items: SkillBudgetItemDto[];
}

export interface McpConfigDto {
  projectKey: string;
  mcpUrl: string;
  jsonSnippet: string;
}

// ---------------------------------------------------------------------------
// Notifications, Governance Audit, Insights, Executions & AI Settings
// ---------------------------------------------------------------------------

export type NotificationType =
  | 'APPROVAL_NEEDED'
  | 'SUBMISSION_READY'
  | 'CHANGES_REQUESTED'
  | 'UPDATE_AVAILABLE'
  | 'REVOCATION'
  | 'ISSUE_REPORTED';

export interface NotificationDto {
  id: string;
  type: NotificationType;
  title: string;
  body: string | null;
  link: string | null;
  createdAt: string;
  readAt: string | null;
}

export interface NotificationPageDto {
  items: NotificationDto[];
  unreadCount: number;
  totalElements: number;
}

export interface AuditChainStatusDto {
  valid: boolean;
  checked: number;
  firstBrokenSeq: number | null;
}

export interface GovernanceAuditEventDto {
  id: string;
  seq: number;
  ts: string;
  actorId: string | null;
  actorType: string;
  actorDisplay: string | null;
  action: string;
  objectType: string;
  objectId: string | null;
  outcome: string;
  detailsJson: string | null;
  prevHash: string | null;
  hash: string;
}

export interface HubMetricsDto {
  totalSkills: number;
  weeklyActiveUsers: number;
  totalInstallations: number;
  submissionsInReview: number;
}

export interface SkillExecutionResultDto {
  executionId: string;
  skillId: string;
  skillName: string;
  version: string | null;
  resultStatus: string;
  resultData: string;
  executionTimeMs: number;
  createdAt: string;
}

export interface SkillRecommendationDto {
  skillId: string;
  name: string;
  category: string;
  rating: number;
  executionCount: number;
  score: number;
}

export interface AiProviderDto {
  name: string;
  type: string;
  dataBoundary: string;
  allowed: boolean;
  keyConfigured: boolean;
}

export interface AiRouteDto {
  purpose: string;
  provider: string;
  model: string;
  temperature: number | null;
  maxTokens: number | null;
  timeoutSeconds: number | null;
  fallbackProvider: string | null;
  fallbackModel: string | null;
}

export interface AiSettingsDto {
  routes: AiRouteDto[];
  providers: AiProviderDto[];
  maxDataBoundary: string;
  dailyTotalEur: number;
  dailyPerUserEur: number;
  spentTodayEur: number;
  gateway?: boolean;
  aliases?: string[];
  gatewayProvider?: string | null;
}

export interface AiTestRequest {
  purpose: string;
  provider: string;
  model: string;
}

export interface AiTestResultDto {
  ok: boolean;
  latencyMs: number;
  message: string;
}
