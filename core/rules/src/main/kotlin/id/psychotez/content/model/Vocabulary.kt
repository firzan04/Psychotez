package id.psychotez.content.model

// Words that the question database stores as text. A name here must never change.
enum class Rights { PRIVATE_COPYRIGHT, OWN_WORK, OPEN_LICENCE }
enum class Lang { ID, EN, ZXX }                       // ZXX = no language: figures, digits, symbols
enum class TextOrigin { SOURCE, USER, MACHINE }
enum class Domain { NUMERICAL, VERBAL, LOGICAL, SPATIAL, SPEED, MEMORY, SITUATIONAL, TECHNICAL, ENGLISH, PERSONALITY, INTERVIEW }
enum class ItemType { SINGLE_CHOICE, MULTI_CHOICE, NUMERIC, TEXT, FIELDS, SOLUTION_SET, CELL_SELECT, PAIRING, SEQUENCE, MATRIX, CLOZE, RATING, LIKERT, FORCED_CHOICE, Q_SORT, PROMPT, BOARD }
enum class Usage { PRACTICE, INSTRUMENT, INTERVIEW }
enum class ItemStatus { ACTIVE, NEEDS_REVIEW, UNKEYED, RETIRED }
enum class ReviewMode { EXACT, SIBLING }
enum class TranslationPolicy { FREE, STEM_ONLY, LOCKED }

/** In the order of trust: the first one that a question has decides. */
enum class KeyOrigin { USER, COMPUTED, PRINTED, HIGHLIGHT, CROSS_MATCHED, AI_SUGGESTED }
enum class AssetKind { VECTOR, RASTER }
enum class JobState { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELLED }
enum class PageState { PENDING, EXTRACTED, FAILED, SKIPPED }
enum class PageMethod { TEXT_LAYER, OCR, NONE }
enum class CandidateState { PARSED, VALID, BLOCKED, PROMOTED, MERGED, EXCLUDED }
enum class Severity { INFO, WARN, ERROR }
enum class PairDecision { PENDING, SAME, DIFFERENT }
