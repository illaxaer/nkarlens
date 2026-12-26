# Changelog fragments

Before merging a feature branch into `master`, add a non-empty changelog
fragment for the branch's app version:

```text
app/changelog.d/<versionName>.md
```

Use Markdown sections with `### Added`, `### Changed`, and/or `### Fixed`
headings and bullet items. Include only the sections you need, for example:

```markdown
### Added
- Offline perspective alignment in Full screen

### Fixed
- Keep paragraphs separate on aligned photos
```

Rules:

- The branch owns its fragment; do not edit `app/CHANGELOG.md` by hand.
- The fragment must contain at least one non-empty section and bullet.
- The publication script folds fragments of all unpublished versions into
  the next published release, so skipped versions keep their notes.
- Publishing fails if the target fragment is missing or empty, or if there
  is nothing to add to `CHANGELOG.md`.
