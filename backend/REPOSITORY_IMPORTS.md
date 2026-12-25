# Public repository imports

## Applying the schema

The existing Spring JPA configuration uses Hibernate ddl-auto=update. Start the backend once with the existing PostgreSQL database and a role that can create tables and indexes. From backend run `mvn spring-boot:run`. On an existing installation take a normal database backup before deployment. No manual data conversion, Docker volume changes, new extension, or migration library is required.

Verify the schema with psql using `\d shared_repositories` and `\d repository_imports`. Confirm the two foreign keys and unique constraints below. If schema updates are disabled, apply the additive schema through the deployment's schema management process before serving requests. Rolling back application code can leave the additional tables in place.

## Data ownership

- Existing users and repositories keep their identifiers and rows. Synchronized rows still have a required user_id and unique (user_id, github_repo_id). They include private memberships. No sync row is backfilled into public storage because synchronization does not imply a user chose to import.
- shared_repositories has a UUID primary key and a unique, required bigint github_repo_id. It stores the last validated public metadata, local timestamps and index state. New imports start at NOT_INDEXED. The original synchronized table keeps its existing status values.
- repository_imports has a UUID primary key, non-null foreign keys user_id to users and repository_id to shared_repositories, a unique pair (user_id, repository_id), and an index on (user_id, imported_at). It records imported_at, updated_at and unavailable. Removing a link leaves shared data intact.
- PostgreSQL transaction advisory locks keyed by GitHub ID serialize concurrent imports. The API reads GitHub before taking this lock. Shared metadata refreshes by GitHub ID and never copies index fields from GitHub.
- A missing or non-public refresh returns 404 and marks only the requesting link unavailable. Previously public details remain readable to associated users. A successful refresh or repeat import clears this flag. GitHub rate limits and temporary failures leave the saved metadata unchanged.

## Reading and managing imports

Use GET /api/repos?importedOnly=true to load personal imports without calling GitHub. The existing GET /api/repos defaults to refresh=true and combines sync results with imports. Use refresh=false to combine stored rows offline. Imported rows appear first, newest first, and take precedence for matching GitHub IDs. Removing an import does not remove a synchronized membership.

POST /api/repos/import accepts owner and repo. It returns 201 for a new link and 200 for an existing one. Use the returned shared repository UUID for GET /api/repos/{id}, POST /api/repos/{id}/refresh and DELETE /api/repos/{id}. Refresh and deletion require a personal import. Unknown or unauthorized IDs return 404. DELETE returns 204.

## Verification

Run `mvn clean compile test` against a development PostgreSQL database. GitHub calls in automated tests are mocked. Integration tests use rollback except the concurrency check, which commits isolated fixtures and removes them in a finally block.
