# github-api 2.x user guide

This guide uses the final 2.x names. In the proof of concept, add `V2` to `GHRepository`, `GHPullRequest`, `GHIssue`,
`GHIssueComment`, `GHIssueState`, `GHLabel`, `GHUser`, `GHCommit`, `GHBranch`, `GHBranchProtection`, `GHRelease`, `GHWorkflow`, `GHWorkflowRun`, `GHWorkflowJob`,
`PagedIterable` and `HttpException`.

## The pattern

```java
GitHub github = GitHub.connect();
GHRepositoryReference repo = github.repository("hub4j/github-api");           // no request

for (GHLabel label : repo.labels().list()) {                                  // plural: list and create
    System.out.println(label.getName());
}
repo.labels().create("stale", c -> c.color("cccccc"));

GHLabel stale = repo.label("stale").read();                                   // singular: read, update, delete
stale = stale.update(u -> u.description("No activity for 90 days"));
stale.delete();
```

- **Plural nouns**, such as `labels()`, have `list` and `create`.
- **Singular nouns with a key**, such as `label("stale")`, have `read`, `readOptional`, `update` and `delete`.
- **Nouns, `get...()` and `is...()` never send a request.** Verbs do.
- **A few actions have their own verb:** `merge`, `close` and `cancel`, and `add` and `remove` for the labels on an issue.

You need no read before a change. This sends one request:

```java
github.repository("hub4j/github-api").pullRequest(5).comments().create("Thanks");
```

## Lists

```java
repo.pullRequests().list();                                                   // open pull requests
repo.pullRequests().list(q -> q.state(GHPullRequestQuery.State.CLOSED).base("main"));
```

`list` sends its first request when you read the first item, and loads one page at a time. Errors appear there too. To stop
early, use a stream:

```java
List<String> titles = repo.pullRequests()
        .list(q -> q.sort(GHPullRequestQuery.Sort.UPDATED).direction(GHDirection.DESC))
        .pageSize(10)
        .stream()
        .limit(10)
        .map(GHPullRequestSummary::getTitle)
        .toList();
```

`pageSize` sets how many items each request asks for, up to 100. `toList()` loads every page. Each loop, `stream()` and `toList()` sends the requests again, so keep the list if you need it
twice.

### Reuse a query

Every method that takes a lambda also takes an instance:

```java
GHIssueQuery stale = new GHIssueQuery().labels("stale");
if (onlyMine) {
    stale.creator("octocat");
}
repo.issues().list(stale);
repo.issues().list(stale.andThen(q -> q.sort(GHIssueQuery.Sort.UPDATED)));    // stale stays as it is
```

## Summaries and full objects

GitHub sends fewer fields in lists. The type tells you what you have, and `read()` gets the rest:

```java
for (GHPullRequestSummary summary : repo.pullRequests().list()) {
    GHPullRequest pull = summary.read();                                      // one request for each pull request
    System.out.println(pull.getTitle() + " +" + pull.getAdditions());
}
```

Every object is also a reference to itself, so `summary.close()` and `summary.comments()` work without the rest.

`read()` always sends a request. If you read the same user or pull request often, keep it in a map:

```java
Map<GHUserSummary, GHUser> users = new HashMap<>();
for (GHPullRequestSummary summary : repo.pullRequests().list()) {
    GHUser author = users.computeIfAbsent(summary.getUser(), GHUserReference::read);
    System.out.println(author.getCompany());
}
```

## Missing values

A getter returns `null` when GitHub did not send the field. A list getter returns an empty list when GitHub sent an empty
list, and `null` only when GitHub left it out.

```java
if (Boolean.TRUE.equals(summary.isDraft())) {
    return;
}
```

`if (summary.isDraft())` also works, and throws a `NullPointerException` if the value is missing. GitHub always sends the
fields of a normal read. Test data and old servers may not.

An enum getter returns `UNKNOWN` for a value that is newer than the library.

## Changes

Objects never change. An update returns a new one:

```java
GHIssue issue = repo.issue(42).update(u -> u.title("New title").assignees("octocat"));
```

- All values in one `update` go out in one request.
- To remove a value, call its `clear` method: `u.clearBody()`. Passing `null` is an error.
- `labels(...)` in an update replaces all labels. To add one, call `issue.labels().add("bug")`.

To see changes that others made, read again:

```java
GHPullRequest pull = repo.pullRequest(5).read();
while (pull.isMergeable() == null) {                                          // GitHub is still working it out
    Thread.sleep(1000);
    pull = pull.read();
}
```

## Missing objects

```java
GHLabel label = repo.label("stale").readOptional().orElseGet(() -> repo.labels().create("stale"));
```

`read()` throws `GHNotFoundException` when GitHub finds nothing, and `readOptional()` returns empty. Any other error throws from
both. GitHub also answers "not found" when the repository is missing or your token cannot see it.

## Kinds of object

| | Plural | Singular | `list` returns | `read` returns |
|---|---|---|---|---|
| Repository | `github.user("x").repositories()`, `github.organization("o").repositories()`, `github.myself().repositories()` | `github.repository("o/r")` | `GHRepositorySummary` | `GHRepository` |
| Pull request | `repo.pullRequests()` | `repo.pullRequest(5)` | `GHPullRequestSummary` | `GHPullRequest` |
| Issue | `repo.issues()` | `repo.issue(5)` | `GHIssue` | `GHIssue` |
| Comment | `issue.comments()`, `pull.comments()` | `issue.comment(id)` | `GHIssueComment` | `GHIssueComment` |
| Label | `repo.labels()` | `repo.label("bug")` | `GHLabel` | `GHLabel` |
| Labels of an issue | `issue.labels()` | | `GHLabel` | |
| Commit | `repo.commits()`, `pull.commits()` | `repo.commit("main")` | `GHCommitSummary` | `GHCommit` |
| Organization | | `github.organization("o")` | | `GHOrganization` |
| User | | `github.user("x")`, `github.myself()` | | `GHUser` |
| Release | `repo.releases()` | `repo.release(id)`, `repo.releaseByTag("v1")`, `repo.latestRelease()` | `GHRelease` | `GHRelease` |
| Release file | `release.assets()` | `release.asset(id)` | `GHReleaseAsset` | `GHReleaseAsset` |
| File | `repo.files()`, `repo.directory("src")` | `repo.file("pom.xml")` | `GHFileSummary` | `GHFile` |
| Branch | `repo.branches()` | `repo.branch("main")` | `GHBranch` | `GHBranch` |
| Branch protection | | `branch.protection()` | | `GHBranchProtection` |
| Timeline | `issue.timeline()`, `pull.timeline()` | | `GHTimelineItem` | |
| Workflow | `repo.workflows()` | `repo.workflow("ci.yml")`, `repo.workflow(id)` | `GHWorkflow` | `GHWorkflow` |
| Workflow run | `repo.workflowRuns()`, `workflow.runs()` | `repo.workflowRun(id)`, `run.attempt(1)` | `GHWorkflowRun` | `GHWorkflowRun`, `GHWorkflowRunAttempt` |
| Workflow job | `run.jobs()`, `attempt.jobs()` | `repo.workflowJob(id)` | `GHWorkflowJob` | `GHWorkflowJob` |

### Repositories of an organization

`github.user("o").repositories()` lists only public repositories. To include private ones, ask the organization:

```java
github.organization("o").repositories().list(q -> q.type(GHOrganizationRepositoryQuery.Type.PRIVATE));
```

### Pull requests

```java
GHPullRequest pull = repo.pullRequests().create("Fix typo", "my-branch", "main", c -> c.body("See #42").draft(true));
pull.labels().add("documentation");
String head = pull.getHead().getSha();
pull.merge(m -> m.method(GHMergeMethod.SQUASH).expectedHeadSha(head));
```

GitHub keeps assignees on the issue with the same number: `pull.issue().update(u -> u.assignees("octocat"))`.

### Issues

GitHub includes pull requests in lists of issues. Skip them with `isPullRequest()`:

```java
repo.issues().list(q -> q.labels("bug")).stream().filter(issue -> !issue.isPullRequest()).forEach(System.out::println);
```

`GHIssueOrPullRequest` is the common type of both:

```java
class Titles {
    void addPrefix(GHIssueOrPullRequest item, String prefix) {
        item.issue().update(u -> u.title(prefix + item.getTitle()));
    }
}
```

### Commits

```java
repo.commits().list(q -> q.from("main").path("pom.xml"));
GHCommit commit = repo.commit("main").read();
System.out.println(commit.getAuthorName() + " changed " + commit.getFiles().size() + " files");
```

`getAuthor()` returns the GitHub account, or null if the email address matches none. `getAuthorName()` comes from Git.

### Files

```java
GHFile file = repo.file("docs/index.md").at("main").read();
String text = new String(file.getContent(), StandardCharsets.UTF_8);
GHFileChange change = file.update("Fix a typo", text.replace("teh", "the").getBytes(StandardCharsets.UTF_8));
System.out.println(change.getCommitSha());

repo.directory("docs").at("main").create("new.md", "Add a page", new byte[0]);
for (GHFileSummary entry : repo.directory("docs").at("main").list()) {
    System.out.println(entry.getType() + " " + entry.getPath());
}
```

- `at` takes a branch, a tag or a commit. Without it, GitHub uses the default branch. To change a file, use a branch.
- To change or delete a file, read or list it first. GitHub refuses the change if someone else changed the file in between.
- `getContent()` returns null for a file above 1 MB. Use `readRaw` for those.

### Bytes

`readRaw` passes the stream to your function and closes it afterwards:

```java
Path target = Path.of("index.md");
long size = repo.file("docs/index.md").at("main").readRaw(in -> Files.copy(in, target));
```

It works for files, release files and logs.

### Releases

```java
GHRelease release = repo.releases().create("v1.0", c -> c.name("1.0").draft(true));
try (InputStream jar = Files.newInputStream(Path.of("app.jar"))) {
    release.assets().create("app.jar", "application/java-archive", jar);
}
release.update(u -> u.draft(false));
```

`repo.latestRelease().readOptional()` is empty if the repository has no release.

### Workflows

```java
GHWorkflowDispatch started = repo.workflow("ci.yml").dispatch("main", d -> d.input("level", "debug"));
GHWorkflowRun run = repo.workflowRun(started.getRunId()).read();
if (run.getStatus() != GHWorkflowStatus.COMPLETED) {
    run.cancel();                                                             // returns before the run stops
}
long failed = repo.workflowRuns().list(q -> q.status(GHWorkflowRunQuery.Status.FAILURE)).readTotalCount();
```

- `dispatch` returns null on GitHub Enterprise servers that do not say which run they started.
- `run.rerun()` starts a new attempt. `run.read()` gives the latest one, and `run.attempt(1).read()` an earlier one.
- `readTotalCount()` sends one request. Only lists whose total GitHub sends have it.

### Branch protection

`replace` sets everything at once, and **turns off what you leave out**:

```java
GHBranchProtectionReference protection = repo.branch("main").protection();
protection.replace(p -> p.enforceAdmins(true)
        .requiredReviews(r -> r.requiredApprovals(1))
        .requiredStatusChecks(c -> c.strict(true).check("build").check("site")));
```

To change one setting, start with the ones that the branch has:

```java
GHBranchProtection now = repo.branch("main").protection().read();
now.replace(now.toOptions().allowDeletions(true));
```

Reviews and checks also have an `update`, which keeps what you leave out:

```java
repo.branch("main").protection().requiredReviews().update(r -> r.requiredApprovals(2));
```

- `readOptional()` is empty if nobody protected the branch. Rulesets are not part of it.
- `check("build")` lets GitHub choose the app that has to report the check. `check("build", -1)` accepts any app.

### Timelines

The items of a timeline have different types:

```java
for (GHTimelineItem item : repo.issue(42).timeline().list()) {
    if (item instanceof GHTimelineComment comment) {
        System.out.println(comment.getComment().getBody());
    } else if (item instanceof GHTimelineLabelChange change) {
        System.out.println(change.getEvent() + " " + change.getLabelName());
    } else if (item instanceof GHTimelineEvent event) {
        System.out.println(event.getEvent() + " at " + event.getCreatedAt());
    }
}
```

Test for `GHTimelineEvent` last, because other types extend it. A kind that the library does not know has this type.

## Equality

Two objects are equal when they have the same address on the same server. A summary equals its full object, and an object equals
its updated copy. To detect changes, use `sameContent`:

```java
GHPullRequest before = repo.pullRequest(5).read();
GHPullRequest after = before.read();
boolean same = before.equals(after);                                          // true: the same pull request
boolean unchanged = before.sameContent(after);
```

After a rename, the old object and the new one are not equal. `repo.latestRelease()` and `repo.workflow("ci.yml")` do not equal what
`read()` returns for them, because GitHub sends the address with the id.

`sameContent` compares everything the library reads. A new version of the library can read more fields.

## Errors

Exceptions are unchecked:

```java
try {
    repo.label("stale").delete();
} catch (GHNotFoundException e) {
    System.out.println("Already gone");
} catch (HttpException e) {
    System.out.println("GitHub answered " + e.getStatusCode());
}
```

All of them extend `GHException`. A lost connection is a `GHException` whose cause is an `IOException`.

## Tests

Options compare by value, and `matches` accepts a lambda or an instance. With Mockito:

```text
GHPullRequestQuery closed = new GHPullRequestQuery().state(CLOSED);
when(pulls.list(argThat(closed::matches))).thenReturn(PagedIterable.of(List.of(pull)));
when(label.read()).thenThrow(new GHNotFoundException("no such label"));
```

`list(any())` compiles and matches both forms.

## From 1.x to 2.x

**Check every `catch (IOException e)`.** 2.x does not throw it. If the `try` block has other code that declares it, the old block
still compiles and never runs. The same is true for `catch (FileNotFoundException e)`.

| 1.x | 2.x |
|---|---|
| `github.getRepository("o/r")` | `github.repository("o/r")`, and `.read()` if you need its data |
| `github.getUser("x")` | `github.user("x").read()` |
| `repo.getPullRequest(5)` | `repo.pullRequest(5).read()` |
| `repo.getPullRequests(OPEN)`, `repo.queryPullRequests()...list()` | `repo.pullRequests().list(...)` |
| `repo.createPullRequest(title, head, base, body)` | `repo.pullRequests().create(title, head, base, c -> c.body(body))` |
| `repo.createIssue(title).body(body).create()` | `repo.issues().create(title, c -> c.body(body))` |
| `issue.comment("x")` | `issue.comments().create("x")` |
| `issue.addLabels("x")` | `issue.labels().add("x")` |
| `issue.setTitle("x")` | `issue = issue.update(u -> u.title("x"))` |
| `label.update().name("x").done()` | `label = label.update(u -> u.name("x"))` |
| `pr.refresh()` | `pr = pr.read()` |
| `pr.getMergeable()` on a listed pull request | `pr.read().isMergeable()` |
| `repo.getCommit(sha)`, `repo.queryCommits()...list()` | `repo.commit(sha).read()`, `repo.commits().list(...)` |
| `repo.getFileContent("a", "main")` | `repo.file("a").at("main").read()` |
| `repo.getDirectoryContent("src")` | `repo.directory("src").list()` |
| `content.read()` | `file.getContent()`, or `file.readRaw(...)` |
| `repo.getLatestRelease()` | `repo.latestRelease().readOptional()` |
| `release.uploadAsset(name, stream, type)` | `release.assets().create(name, type, stream)` |
| `branch.enableProtection()...enable()` | `repo.branch("main").protection().replace(p -> ...)` |
| `issue.listEvents()` | `issue.timeline().list()` |
| `run.downloadLogs(...)` | `run.logs().readRaw(...)` |
| a call that returned `null` for a missing object | `readOptional()` |
| `catch (IOException e)` | `catch (GHException e)` |
| `catch (GHFileNotFoundException e)` | `catch (GHNotFoundException e)` |

If `body` can be null, leave it out: `if (body != null) c.body(body);`.
