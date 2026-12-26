# github-api 2.x: API design

Status: fourth version, 2026-12-26, with a proof of concept. The code is on branch `v2-api-poc`. The [user guide](user-guide.md)
shows the API from the caller's side. [Webhooks](webhooks.md) have their own design.
The [critique](critique.md) and the [downstream reviews](downstream) cover the first version, commit 1907f59e1: the last section
says what changed since. This design settles #589 and replaces the "API review" step of the 2.0 plan.

## Problems in the current API

Counts are from `main` at c021b563c.

1. **Getters send requests.** 194 `get*()` methods declare `IOException`. Most of those can call GitHub, and nothing in
   the name says which. Unchecked exceptions would remove the only hint.
2. **Getters change their object.** GitHub returns fewer fields in lists than in single reads. 1.x uses one class for
   both, and a getter that needs a missing field reloads the whole object in place (`populate()`). After
   `pr.getMergeable()`, `pr.getTitle()` can return a different title.
3. **Changing an object works in several ways.** `setTitle()` sends a request and leaves the object stale.
   `set().name()` sends a request and returns a new object. `update().name().done()` sends one request for many
   values, and none if the caller forgets `done()`.
4. **Listing works in several ways.** `getPullRequests(state)`, `listIssues(state)` and `queryPullRequests().list()` do the
   same job. GitHub keeps adding filters: of its 274 paged lists, 121 take at least one and 69 take two or more.
5. **`GHRepository` is too large.** It has about 222 public methods, and about 148 start with `list`, `get`, `create`,
   `query` or `search`.

## The rules

1. **Plural nouns are collections.** `repo.pullRequests()` has `list` and `create`.
2. **Singular nouns are references.** Most have a key: `repo.pullRequest(5)` has `read`, `readOptional`, `update` and `delete`.
   `repo.latestRelease()` has none, because there is only one.
3. **Nouns and getters never send a request.** Verbs do. Getters start with `get`, `is`, `has` or `can`.
4. **Objects never change.** `update`, `close` and `read` return a new object.
5. **A type has only fields that GitHub sends for it.** Partial objects have their own type.
6. **Null means that GitHub did not send the field.** An empty list means that GitHub sent an empty list.
7. **Actions return what GitHub returns**, as a type.

There is one way to do each thing. The five verbs are `create`, `read`, `update`, `delete` and `list`. Other verbs are for two cases
only: `add` and `remove` change membership, such as the labels on an issue, and named actions such as `merge` and `close` create no
object. `readOptional` and `readRaw` are forms of `read`.

One named action is for settings: `replace`. `update` keeps what the caller leaves out, and `replace` turns it off. GitHub decides which
of the two an address has, and the name of the verb says so.

## References

A reference holds only an address, so it needs no read:

```java
github.repository("o/r").pullRequest(5).comments().create("Thanks");   // one request
```

Data types extend their reference. The chain for pull requests is:

```text
GHPullRequestReference      address: read, update, merge, close, comments(), labels(), commits(), issue()
  GHPullRequestSummary      + the fields that lists have
    GHPullRequest           + the fields that only a single read has
```

- Actions are written once, on the reference, and work on all three.
- `summary.read()` returns the full object. `pull.read()` reads it again.
- Code that takes a `GHPullRequestSummary` accepts the full type too.

| GitHub schema | Summary | Full | Only in the full type |
|---|---|---|---|
| `pull-request-simple` | `GHPullRequestSummary` | `GHPullRequest` | mergeable, line counts, who merged it |
| `simple-user` | `GHUserSummary` | `GHUser` | name, company, counts, creation time |
| `minimal-repository`, `repository` | `GHRepositorySummary` | `GHRepository` | parent, source, subscriber count |
| `commit` | `GHCommitSummary` | `GHCommit` | line counts, files |
| `organization-simple`, `organization-full` | `GHOrganizationSummary`, not in the POC | `GHOrganization` | name, company, counts, creation time |
| `issue`, `label`, `issue-comment` | none | `GHIssue`, `GHLabel`, `GHIssueComment` | lists return every field |

GitHub has two partial repository schemas, and the summary has the fields both share. GitHub has one commit schema and does not
say that lists leave out `stats` and `files`, so we define that summary by hand.

### More than one way to find an object

The parent holds the nouns and the collection holds the verbs. Another way to find an object is therefore another noun on the parent, not
a method of the collection:

```java
repo.releases().list();                             // the collection: list and create
repo.release(5).read();                             // GET releases/5
repo.latestRelease().read();                        // GET releases/latest
repo.releaseByTag("v1").read();                     // GET releases/tags/v1
```

Most types need only the plural noun and the singular one. GitHub's description has 308 `GET` paths that return one object, and about a
dozen kinds of object have a second selector:

| Object | Own address for each | One address for all | In 2.x |
|---|---|---|---|
| Release | id, `latest`, `tags/{tag}` | | `release`, `latestRelease`, `releaseByTag` |
| Pages build | id, `latest` | | one more noun |
| User | login, account id, the token's user | | `user`, `myself` |
| App installation | id, or by organization, repository or user | | a noun on each parent |
| File | path, `readme` | | `file`, one more noun for `readme` |
| Team | organization and slug, team id (deprecated) | | the first only |
| Workflow | | id or file name | `workflow(long)`, `workflow(String)` |
| Commit, Git tree | | SHA, branch or tag | `commit(String)` |
| Pages deployment | | id or commit SHA | one noun |
| Pull request artifact | | number or name | one noun |
| Copilot space collaborator | | name or numeric id | one noun |

A noun has the verbs that GitHub accepts at its address. `releases/latest` accepts only `GET`, so `latestRelease()` can only read, and
`assets()` is on the release that it returns. A workflow accepts its file name everywhere, so `workflow("ci.yml")` has every verb.

`directory(path).at(ref)` is the one noun on a collection. It selects the branch for the whole directory.

## Bytes

`readRaw` gets bytes instead of an object. The caller passes a function that reads the stream, and gets what it returns:

```java
long size = release.asset(7).readRaw(in -> Files.copy(in, target));
```

The library opens and closes the stream, so nobody can forget to. An error from GitHub throws before the function runs. A log has only
`readRaw`, because GitHub sends no object for it.

An upload is a `create` with a stream. It goes to another host, and the library derives that host from the address of the API. GitHub
also sends it as `upload_url`, but using that would cost a read.

## Files

A path means something only on a branch, so the branch is part of the address:

```java
GHFile file = repo.file("docs/index.md").at("main").read();
file.update("Fix a typo", content);                 // sends the SHA that this object has
repo.directory("docs").at("main").list();
```

- `at` also takes a tag or a commit. Without it, GitHub uses the default branch.
- `update` and `delete` are only on objects that GitHub sent, because GitHub requires the SHA of the content that they replace. A
  reference has no SHA. If someone changed the file in between, GitHub refuses the change.
- Both return a `GHFileChange` with the new commit. A deletion has no file. Returning only the file would lose the commit, and finding it
  takes a request that can return a later commit of someone else.
- GitHub uses one address for files and directories. `file(path).read()` on a directory throws an error that says so, and so does
  `directory(path).list()` on a file.

## Options

`list`, `create`, `update` and `merge` accept a lambda or an instance:

```java
repo.pullRequests().list(q -> q.state(CLOSED));

var closed = new GHPullRequestQuery().state(CLOSED);
repo.pullRequests().list(closed);
repo.pullRequests().list(closed.andThen(q -> q.base("main")));         // closed stays as it is
```

Each method has one signature, `list(Consumer<GHPullRequestQuery>)`. An options instance is itself a `Consumer` that copies its
values. Two overloads would make `list(any())` ambiguous in Mockito, and a stub for one form would miss the other.

- **Options hold only data.** They cannot send anything, so there is no `done()` to forget.
- **Options do not know their repository.** One query works for many. `head("fix")` gets its owner when `list()` runs.
- **Each call copies the values when it starts.** The lambda runs once, before the call returns.
- **`null` is an error.** To remove a value, call `clearBody()`. Leaving a value out keeps it.
- **Required values are parameters** of `create`, so the compiler checks them.

### Page size

The page size belongs to the result: `list().pageSize(50)`. It returns a new iterable and leaves the first as it is. Of GitHub's 274
paged lists, 153 have no filter, and those need no options class. They have only `list()`.

### Totals

GitHub sends some lists inside an object with the total. Those return `PagedIterableWithTotal`, whose `readTotalCount()` sends a request
of its own for one item. Other lists have no such method, because GitHub does not tell.

## Settings that replace each other

GitHub's request for branch protection replaces every setting. A method named `update` would turn off what the caller forgot:

```java
protection.replace(p -> p.enforceAdmins(true));                        // turns off everything else
protection.requiredReviews().update(r -> r.requiredApprovals(2));      // changes only that
protection.replace(protection.read().toOptions().allowDeletions(true));
```

- About 65 operations of GitHub are named "set" or "replace". They get this verb.
- GitHub reads and writes these settings in different forms. `toOptions()` converts them, by hand.
- `toOptions()` copies only the settings that this version of the library knows. If GitHub adds one, `replace` turns it off. A request
  that merges in the library would have the same problem and hide it.
- Two callers that read, change and replace at the same time overwrite each other. GitHub offers nothing against that.
- Options can have options of their own: `p.requiredReviews(r -> r.requiredApprovals(2))`. The same class serves the part's own
  `update`.

## Lists with several types of item

A timeline holds labels, comments, commits and more, and they share almost no fields. Each shape has a type:

```java
for (GHTimelineItem item : issue.timeline().list()) {
    if (item instanceof GHTimelineComment comment) {
        System.out.println(comment.getComment().getBody());
    } else if (item instanceof GHTimelineLabelChange change) {
        System.out.println(change.getActor().getLogin() + " " + change.getEvent() + " " + change.getLabelName());
    }
}
```

```text
GHTimelineItem                the kind, which is all that every item has
  GHTimelineEvent             + id, actor, time: also for every kind that the library does not know
    GHTimelineLabelChange     + the label
    ...
  GHTimelineComment           holds a GHIssueComment, with its verbs
  GHTimelineCommit            what Git knows: no actor and no id
```

- One class with every getter would break rule 5: most getters would return null for most items.
- Callbacks such as `onComment(c -> ...)` need one method per type, and make it hard to stop early. They can come later, on top of this.
- The classes are not `sealed`: a new subtype could break callers that match every type. `getEvent()` is a `String`, because GitHub sends kinds that its description
  does not have, such as `merged` and `head_ref_force_pushed`.
- A later version can give a kind its own subclass of `GHTimelineEvent`. Code that expects `GHTimelineEvent` still works.
- Items have no address, so an item equals only itself.

GitHub has two more such lists: the events of an issue, and the rules of a branch.

## Organizations

`getOwner()` returns a `GHUserSummary` for users and organizations, because GitHub sends the same fields for both.
`getType()` tells them apart, and `organization()` gives the organization with that login:

- `github.user("o").repositories()` lists the public repositories.
- `github.organization("o").repositories()` also lists the private ones that the token can see, and has `create`.

A user and an organization with the same login have different addresses, so they are not equal.

## Missing and unknown values

- Records and getters use `Integer`, `Long` and `Boolean`. `if (pull.isMerged())` throws if the value is missing. A primitive
  would answer `false`.
- A missing list is null. An empty list is empty.
- Records store enums as `String`. The getter returns null for a missing value and `UNKNOWN` for one that this version does not
  know. Options refuse to send `UNKNOWN`.
- `ALL` is a state to search for, not a state an issue has, so it is only in the query's own enum.

Because every field can be missing, we need no list of the fields each GitHub Enterprise version sends.

## Equality

Two objects are equal when their address is equal: the server, the path and the key. This holds for references, summaries and full
objects, for commits in different forks, and for the same user id on two servers. GitHub ignores case in owners and repository
names, and so does the comparison.

Two addresses of one thing are not equal, because only GitHub knows that they lead to the same place:

| Address | Equals what GitHub returns for it? |
|---|---|
| `workflow(172)` | yes |
| `workflow("ci.yml")` | no, GitHub sends the address with the id |
| `latestRelease()`, `releaseByTag("v1")` | no, the same |
| `file("a").at("main")` | yes |
| `file("a")` | no, GitHub adds the name of the default branch |

To compare, or to use one as the key of a map, use the object that `read()` returns.

- `sameContent(other)` compares the data, to detect changes.
- An object without an address equals only itself.
- An object read before a rename does not equal one read afterwards.
- JSON parsed without a connection belongs to no server, so it does not equal an object from GitHub.

An object's address comes from the `url` that GitHub sent, which has the current name even if the caller used an old one. A
repository uses `full_name` first, because webhook payloads put a web address in `url`.

## Issues and pull requests

`GHIssueOrPullRequest` is a public interface with the shared getters, `comments()`, `labels()` and `issue()`. `GHIssue` and
`GHPullRequestSummary` implement it. `issue()` gives the issue with the same number, where GitHub keeps labels, assignees and
comments.

It is an interface because both types already extend their own reference. Only the library implements it, so later versions can
add methods.

## Records inside

Each class wraps a record from `org.kohsuke.github.internal.records`. The record has the fields of GitHub's schema that the mapping
uses. It is `public` because Java requires that across packages, but it is not part of the API:

```java
public record PullRequestRecord(
    @JsonUnwrapped PullRequestSummaryRecord summary,
    Boolean mergeable,
    Integer additions,
    ...) {
}
```

- Jackson 2.22 maps this with no custom code. The wrapper gets the record through a constructor.
- Records stay internal because adding a field to a public record changes its constructor and breaks its patterns.
- Java 27 warns when a library changes a `final` field by reflection, and says that a later release will block it. The current
  classes depend on that for their `root` field. The new classes do not.

## Errors

- Every exception is unchecked and extends `GHException`.
- `HttpException` carries the status code. `GHNotFoundException` extends it for 404 and 410.
- `readOptional()` returns empty for those two and throws for everything else.
- If GitHub's answer is good and reading it fails, that is a plain `GHException` too. It has no status, because 200 is no error.
- A lost connection is a plain `GHException` with the `IOException` as its cause.

GitHub answers 404 for a missing object, a missing parent and a token without access. The library cannot tell them apart.

## Names

A name that is empty, `.` or `..`, or has such a part, throws before any request.

## Tests of callers

- `PagedIterable.of(items)` and public constructors for exceptions
- `options.matches(...)`, which accepts a lambda or an instance: `argThat(closed::matches)`

## How the code fits together

| Class | Job |
|---|---|
| `GHEndpoint` | One address. Sends requests, converts exceptions, compares addresses. |
| `GHReference` | Base of references and objects: equality and `toString`. |
| `GHSnapshot` | Interface of objects that have data: `sameContent`. |
| `GHPullRequests` and the like | One collection: `list` and `create`. |
| `GHOptions` | Base of all options. |
| `*Record` | The data. |

The base classes are public with package-private constructors. Public methods in hidden base classes fail under reflection.

## What the POC covers

Repository, pull request, issue, label, user, organization, commit and issue comment. Then the probes: file contents, releases with their
assets, workflow runs with attempts, jobs and logs, branches with their protection, and the timeline of an issue. It sits beside the old API in `org.kohsuke.github`.

New types whose final name is taken have a temporary `V2` suffix, such as `GHPullRequestV2`. The documents use the final names.

## Probes

The first entities were alike. A probe is an entity that we expect to break a rule. We write the caller's code first, then make the
generator produce it.

| Probe | What broke | What we did |
|---|---|---|
| Files | One address holds a file or a directory | Two nouns, and an error that names the other |
| Files | A change needs a value that only a read gives | `update` and `delete` on the object, not on the reference |
| Files | `update` cannot return the new object: GitHub sends a file and a commit | `GHFileChange` |
| Files | The caller chooses the address of a new object | `create(path, ...)` with PUT |
| Files | A raw read of a directory returns its list as JSON | `readRaw` throws |
| Releases | An object without a key, and three addresses for one release | `latestRelease()` and `releaseByTag(tag)` can only read |
| Releases | Bytes in both directions, and a second host | `readRaw`, and `create` with a stream |
| Runs | Lists inside an object with the total | `PagedIterableWithTotal` |
| Runs | Two kinds of key for one workflow | `workflow(String)` and `workflow(long)` |
| Runs | GitHub accepts `cancel` and `rerun` and sends nothing | They return `void`. Read the run to see its status |
| Runs | An attempt has the fields of a run, but another address and other verbs | `GHWorkflowRunAttempt`, a type of its own |
| Runs | Starting a workflow returns a run only on new servers | Null on the others |
| Protection | The request turns off what it leaves out | The verb `replace`, `toOptions()`, and `update` for the parts |
| Protection | Settings inside settings | Options with options of their own |
| Protection | GitHub sends no name and no branch, only an address | The endpoint comes from the whole address |
| Protection | No check of an app means "any app" when reading, and "choose one" when writing | `toOptions()` sends -1, GitHub's number for any |
| Timeline | Many types in one list, some undocumented | Subtypes, and a type for the rest |
| Timeline | A comment in it is a whole object | `getComment()` returns a `GHIssueComment` |

Still to do: collaborators, search, and two webhook payloads.

These came up and are not solved:

- **The client drops the body of every answer with status 202.** GitHub documents a body for 45 such operations, for example the new
  repository when you create a fork. It breaks rule 7. The code is shared with the old API.
- **An upload loads the whole file into memory.** This also comes from shared code.
- **`GHWorkflowRun` and `GHWorkflowRunAttempt` have no common type.** `GHIssueOrPullRequest` is the example if callers need one.
- **Teams and apps are only names** in a protection and in a timeline, until they have types.
- **The writes of branch protection ran only against a fake server.**
- **`check_suite`, `pull_requests` and `head_commit` of a run** need types for objects with a few fields or no address.
- **The list of a directory calls a submodule a file.** `read()` gives the correct type.

## Scope of 2.0

2.0 waits until every entity uses this style. A mix would break rule 3, because an old getter can still send a request. Release
candidates before that can have both.

## Generation

Every entity by hand is too much code: pull requests alone take 15 files and 1,121 lines. A generator is part of 2.0.
[Its guide](generator.md) says how to use it.

**Status, 2026-12-26:** it writes 208 files with 13,811 lines from a mapping of 1,949 lines. That is every class of this POC except the shared
base classes, `GHIssueOrPullRequest` and `GHBranchProtectionCopy`. It also writes the native-image lists.

It found problems that hand-written code hid: `GHIssueStateReason` lacked `DUPLICATE`, and GitHub's description gives no format for the
avatar address of an organization.

- **Input:** a pinned copy of GitHub's OpenAPI description, and a mapping file that we write. The mapping has what the description
  does not: type names, nouns, which schemas form a summary and its full type, and names to keep from 1.x.
- **Output:** records, getters, options, enums, webhook payloads, native-image lists, and tests of fields and request parameters.
- **By hand:** `GHEndpoint`, `GHReference`, `GHOptions`, `PagedIterable`, exceptions, and methods that do more than one request or
  need a rule of their own.
- **We commit the output.** A GitHub change then arrives as a pull request with a diff that we review. Users and the build do not
  run the generator.
- **Check:** a test fails if a generated file differs from what the mapping gives.

Removing a field from the description must not remove a getter within 2.x. The build compares each release with japicmp.

## Next steps

1. **The other probes**, two webhook payloads among them.
2. **All other entities and webhooks**, in groups small enough to review.
3. **Migration recipe.** It must flag `catch (IOException e)` and `catch (FileNotFoundException e)` blocks that still compile but
   never run. Five of the ten projects have them.

This follows rc.9, which has the package move, Java 17 and unchecked exceptions.

## Open questions

1. **Search** has no rule yet.
2. **Should ids be `String`?** They are `Long` now. No caller calculates with them. This must be final before 2.0.
3. **Must 1.x and 2.x share one connection?** Jenkins plugins pass a `GitHub` to each other.

## What changed after the critique

| Critique item | Result |
|---|---|
| 1. Names need validation | Fixed, with a test |
| 2, 4. Address needs `url`, nothing works without a read | References |
| 3. Webhooks | [Separate design](webhooks.md) |
| 5. Equality | By address, plus `sameContent` |
| 6. Missing values | Nullable types, `UNKNOWN` |
| 7. No shared type for issues and pull requests | `GHIssueOrPullRequest` |
| 8. Actions return too little | They return GitHub's answer: the comment, the labels, a merge result |
| 9. `readFull()` and `reload()` | Both are `read()` |
| 10. `github.repositories()` | Replaced by `github.repository(name)` and `github.myself().repositories()`, and `github.organization(name).repositories()` |
| 11. Tests | One signature, `matches`, `PagedIterable.of`, public constructors |
| 12. Cost per entity | One method in place of two overloads. Generation is part of 2.0 |
