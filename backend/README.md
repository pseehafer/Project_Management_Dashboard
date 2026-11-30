# Backend: Spring Boot API + in-app filesystem

Java 21 · Spring Boot 4.2 · MySQL 8 · Flyway · JUnit/MockMvc + H2 for tests.
The backend also serves the pages in `../UI_pages`, so open everything through
`http://localhost:8080` (opening the HTML files directly won't work).

## Run it

You need **Java 21**. You don't need Maven: use the wrapper (`mvnw.cmd` on Windows, `./mvnw` on Mac/Linux).

### With MySQL (normal development)

1. Install **MySQL 8 Community Server**.
2. Once, in MySQL Workbench or the `mysql` shell (choose your own password):
   ```sql
   CREATE DATABASE project_management CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'pmd'@'localhost' IDENTIFIED BY 'pmd_dev_password';
   GRANT ALL PRIVILEGES ON project_management.* TO 'pmd'@'localhost';
   ```
   If you use a different password, set it before starting: `$env:DB_PASSWORD = "..."` (PowerShell).
   `DB_USER` and `DB_URL` work the same way.
3. Start the app:
   ```
   cd backend
   .\mvnw.cmd spring-boot:run
   ```
   The first start creates all tables (Flyway, `src/main/resources/db/migration`) and loads
   sample data (`db/dev`). The database must be **empty** before that first start. If you
   imported `database.sql` by hand earlier, drop and recreate it.
4. Open <http://localhost:8080> and click **Files**.

### Without MySQL (quick try-out / demo fallback)

```
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev,h2"
```
Same app and sample data, but the database and uploaded files live in memory.
**Everything is reset when the app stops.**

### Acting as different users (until login exists)

There is no login yet. In the `dev` profile, add `?as=<id>` to any page URL to act as a
sample user for that browser tab (the footer of the Files page shows who you are):

| id | user  | Capstone Demo | Side Project |
|----|-------|---------------|--------------|
| 1  | alice | owner         | member       |
| 2  | bob   | member        | owner        |
| 3  | cara  | viewer (read-only) | none    |
| 4  | dave  | none          | none         |

Task "Design database" is In Progress by **bob**: files attached to it are read-only for
everyone else. Try `kanban.html?as=1` and `kanban.html?as=2` in two tabs.

## Tests

```
.\mvnw.cmd verify
```
Runs every test on an in-memory H2 database (no MySQL needed) and writes a coverage report
to `target/site/jacoco/index.html`.

| Test class | What it covers |
|---|---|
| `FolderApiTest`, `FileApiTest`, `LockAndTaskApiTest`, `ExportApiTest` | The REST API end to end: TC-05, TC-07, TC-08 and TC-09, read-only task files, copies, moves, deletes |
| `AccessPolicyTest` | Every role × action × lock combination |
| `NameRulesTest`, `FolderIndexTest`, `TreeBuilderTest`, `FileStorageTest` | Name rules / auto-rename, the folder tree, the Composite tree, both storage strategies |
| `MigrationTest`, `DevSeedTest` | The Flyway scripts and the sample data load |

API tests reset the database from `src/test/resources/fixture.sql` before each test.

## How it's built

```
com.pmd
├── auth/      CurrentUserProvider (who is calling) + the temporary dev stub
├── common/    ApiException + GlobalExceptionHandler -> {"error": CODE, "message": "..."}
├── project/   MemberRepository (project_member), ProjectRole
├── task/      TaskRepository, read-only GET /api/projects/{id}/tasks
├── activity/  ActivityLogger -> activity_log (Profile page "Productive Activity")
└── files/     the filesystem
    ├── FileSystemService   one entry point for every filesystem operation
    ├── AccessPolicy        all permission + read-only rules
    ├── NameRules           name checks and "report (1).pdf" auto-rename
    ├── FolderIndex         path / breadcrumb / subtree questions
    ├── ExportService       project or folder -> .zip
    ├── *Repository         SQL (JdbcClient)
    ├── storage/            FileStorage: LocalDiskStorage (default), InMemoryStorage
    ├── tree/               FsNode, FolderNode, FileNode, TreeBuilder
    └── api/                controllers + JSON request/response records
```

**Data model** (`db/migration/V2__filesystem.sql`). `task_file` is replaced by:
- `folder` stores each folder and its parent; the project's root folder has `parent_id = NULL`.
  Each user's top level is the list of projects they're a member of.
- `project_file` has one row per file: which folder it's in, an optional `task_id`, and `copied_from_id`.
  The bytes are stored on disk as `storage/<projectId>/<uuid>`, so names never touch disk paths
  and rename/move are just SQL updates.

**Rules**:
- Non-members get 404. Viewers can only read (403 on writes).
- Members and owners can change things, except files attached to a task someone else has
  In Progress (423). Anyone can still download or copy those files.
- A clashing upload, move or copy is auto-renamed. An explicit rename to a taken name is rejected (409).
- Allowed types and the 25 MB limit are set in `application.properties`.

**Design patterns** (for the design document / class diagram):

| Pattern | Where |
|---|---|
| Composite | `files/tree/`: folders and files share `FsNode`, so zip export, sizes and counts walk any depth |
| Strategy | `files/storage/FileStorage` with `LocalDiskStorage` / `InMemoryStorage`, chosen by `app.files.storage-type` |
| Facade | `FileSystemService`: controllers never touch repositories or storage directly |
| Repository / DAO | `FolderRepository`, `FileRepository`, `TaskRepository`, `MemberRepository` |
| MVC | controllers (`files/api`) · services + repositories · the HTML/JS views in `UI_pages` |

## API

All JSON. Errors look like `{"error": "FILE_LOCKED", "message": "Read-only: bob is working on \"Design database\""}`.

| Method & path | Purpose | Min role |
|---|---|---|
| `GET /api/fs/projects` | Your top-level folders (one per project), with `role` and `rootFolderId` | — |
| `GET /api/projects/{id}/tree` | Folder tree with file counts and sizes | viewer |
| `GET /api/folders/{id}` | Folder contents, breadcrumb, `canWrite`; files have `locked` / `canEdit` | viewer |
| `POST /api/folders` `{parentId, name}` | New folder | member |
| `PATCH /api/folders/{id}` `{name?, parentId?}` | Rename / move | member |
| `DELETE /api/folders/{id}` | Delete with everything inside | member |
| `GET /api/folders/{id}/zip` · `GET /api/projects/{id}/export` | Download as zip (409 "Project has no files" if empty) | viewer |
| `POST /api/folders/{id}/files` multipart `files`, optional `taskId` | Upload one or more files | member |
| `GET /api/files/{id}` · `GET /api/files/{id}/content` | Details · download | viewer |
| `PATCH /api/files/{id}` `{name?, folderId?}` | Rename / move | member |
| `DELETE /api/files/{id}` | Delete | member |
| `POST /api/files/{id}/copy` `{folderId?, taskId?}` | "Make my copy" | member |
| `PUT /api/files/{id}/task` `{taskId}` · `DELETE /api/files/{id}/task` | Attach to / detach from a task | member |
| `GET /api/projects/{id}/tasks` | Kanban cards (read-only) with assignee and `fileCount` | viewer |
| `GET /api/tasks/{id}/files` | Files attached to a task | viewer |

## When you build the next features

- **Login.** Write a `CurrentUserProvider` that returns the logged-in user's id (e.g. from a
  Spring Security session), then delete `DevHeaderCurrentUserProvider`, the `?as=` block in
  `UI_pages/js/api.js`, and `app.dev.default-user-id`. Nothing in `files/` changes.
- **Creating a project.** Also insert the creator into `project_member` with `role = 'owner'`
  (membership is what every permission check reads). The root folder is created automatically.
- **Deleting a project.** Call `FileSystemService.deleteAllFilesOfProject(projectId)` in the same
  transaction, or the uploaded bytes stay on disk.
- **Task API.** The read-only rule reads `task.status` and `task.assignee_id`. Set the assignee
  when a task moves to `in_progress`, and clear it when the task goes back to `todo`.
- **Projects page ⋮ menu (from the sketch).** Browse → `files.html?project=<id>`,
  Export → `download('/api/projects/<id>/export', ...)` from `js/api.js`.
- **Schema changes.** Add a new `V3__what_changed.sql`. Never edit `V1`/`V2` after they have run
  on someone's database (Flyway checks them).
