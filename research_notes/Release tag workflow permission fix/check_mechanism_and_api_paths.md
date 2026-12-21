# GitHub "refusing to allow a GitHub App to create or update workflow ... without `workflows` permission": mechanism, and which tag-creation paths trigger it for GITHUB_TOKEN

Research date: 2026-12-21. Confidence ratings: High / Medium / Low.

## Q1: What does the check inspect when a new ref (tag) is pushed, and why was the 0.9.0 tag rejected?

### Takeaway
GitHub does not look at the commits the new tag "adds". It checks whether each workflow file in the pushed ref's tree, matched by path and contents, already exists on some **branch**. If it does not, a token without `workflows` permission is refused. GITHUB_TOKEN can never have that permission. The 0.9.0 rejection was a race. The run tagged 3a279a6, but PR #17 (e463432, which edited `verify.yml`) merged into master 5 seconds before `git push origin --tags` ran. At push time, 3a279a6's `verify.yml` no longer matched any branch. Confidence: High that it was the race. Medium-High on the exact rule.

### Cited Findings
- **The only official statement found.** GitHub's OAuth scopes doc describes the `workflow` scope as "Grants the ability to add and update GitHub Actions workflow files. Workflow files can be committed without this scope if the same file (with both the same path and contents) exists on another branch in the same repository." — [GitHub Docs: Scopes for OAuth apps](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/scopes-for-oauth-apps)
- **Tag on a non-tip commit, refused (blinkbitcoin, Sep 2026).** Reporters inferred that GitHub "treats a new tag ref as 'creating' the workflow files in its commit, comparing them against the default branch's current tip". Their test matrix (all `contents: write`): commits whose workflows matched the tip were OK. Commits before 3c3ec86 (a `ci.yml` change) got a 403. Adding `pull-requests`/`actions` permissions made no difference. No rulesets or branch protection were involved. — [blinkbitcoin/shared-workflows#29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- **Same failure on a commit already on `main` (Feb 2025).** The tagged commit was on `main` but was `HEAD^`, and the tip had just edited the workflow. The tag push failed. Per the reporter, it fails when the tagged commit's `.github/workflows/` "differ from those on the latest commit of any branch". It remains a labeled bug with no staff answer. A GitHub support ticket was closed without a fix. Comments from Jan 2026 say it "worked earlier this week" and then broke, suggesting hardening around Jan 17–20, 2026. — [community discussion #151442](https://github.com/orgs/community/discussions/151442)
- **Same race in another project (Nov 2026).** The tagged commit 27ee8f5 changed no workflow files since the previous tag (`git log v0.16.0..27ee8f5 -- .github/workflows` is empty). It was still refused, because Dependabot merged a `codeql.yml` change to main about 4 minutes earlier. Earlier releases that did change workflows tagged fine, because they tagged the tip. The reporter's conclusion: GitHub "compares a new tag's tree with the default branch tip, not the commits the tag adds" ("inferred from the run"). — [NCodeGroup/project-template#653](https://github.com/NCodeGroup/project-template/issues/653)
- **Same race with semantic-release.** It pushed tag v0.2.0 at de411d5 "about 16 seconds after #2 merged and changed `.github/workflows/pr-title.yml` on `main`", and GitHub rejected it. — [search summary of alon710/arbox-sdk PR #2](https://github.com/alon710/arbox-sdk/pull/2) (not fetched directly)
- **The intermittency matches the "another branch" rule.** One PR describes the refusal as hitting "a tag whose commit carries workflow files that no branch carries". It is intermittent because a push goes through whenever some other branch happens to carry the same file. — [sjawhar/pivot#585](https://github.com/sjawhar/pivot/pull/585)
- **Oldest report found (2020).** The reporter could delete tags, but pushing a new tag at an older commit failed with "refusing to allow a bot to create or update workflow `.github/workflows/releasetracker.yml`", even though they had not changed that workflow. — [community discussion #26164](https://github.com/orgs/community/discussions/26164)
- **Concrete case (gustavkarlsson/track, checked with `gh`/`git` in this repo):**
  - Run 50803327020 was a `workflow_dispatch` with headSha `3a279a6`, created at 12:43:51Z.
  - master tip moved to `e463432` ("Enable emulator metrics collection explicitly (#17)", a one-line edit to `.github/workflows/verify.yml`), with committer time 12:46:05Z.
  - `git push origin --tags` ran at 12:46:09–10Z and was rejected, naming only `.github/workflows/verify.yml`.
  - `3a279a6` also *added* `release.yml` relative to the previous tag 0.8.0 (8c5566a). That file was not named, because it was identical on the tip. This matches the "same path+contents exists on a branch" rule and contradicts "diff against the previous tag".
- **Side finding:** remote tag `0.9.0` now points at `e463432`, not at `3a279a6` (the commit the run built and published). The two commits differ only in `verify.yml`. — local `gh api repos/gustavkarlsson/track/git/ref/tags/0.9.0`

### Inferences
- The tag was not on HEAD of master at push time. The run's checkout was HEAD when it started, but master advanced during the ~2.5-minute Gradle publish step. Without the concurrent merge of #17, the original `git push --tags` would very likely have succeeded. (High)
- Whether the tag points at the latest commit matters only indirectly. The tip of master is by definition "on a branch", so its workflow files always pass. An older commit passes only if its workflow files are byte-identical to those on some branch. (Medium-High)
- Tags apparently do not count as "another branch". Otherwise 0.8.0 or similar refs would have whitelisted files. The docs say "branch". (Medium)
- `git push origin --tags` pushes all local tags, but existing identical tags are no-ops. Only 0.9.0 was new, so this did not contribute. (High)

### Gaps
- GitHub has no documentation specific to tags or ref creation. The doc quote is about commits and OAuth scopes. That the same rule applies to new tag refs and GitHub App tokens is inferred from consistent reports.
- It is unclear whether "branch" means any branch, or only the default branch. The phrasing in #151442 says "any branch", and the docs say "another branch".
- The exact change behind the reported Jan 2026 hardening is unknown.

## Q2: Do API-based ref creation paths (REST git/refs, Releases API, GraphQL createRef, git/tags + refs) bypass the check for GITHUB_TOKEN?

### Takeaway
Probably not. The best current evidence (Sep 2026) shows `POST git/refs` and `gh release create --target <sha>` failing in exactly the same cases as `git push`. They return a generic `403 Resource not accessible by integration` instead of the descriptive message. Several projects switched to the API on the belief that it bypasses the check, but none showed a success in the failing (non-tip, workflow-diff) case. Confidence that the API does NOT bypass: Medium-High.

### Cited Findings
- **Same token and script, all three paths fail the same way (blinkbitcoin, Sep 2026).** `gh release create TAG --prerelease --target <sha>`, `POST git/refs` and `git push refs/tags/...` all "failed for some main commits, succeeded for others". The API paths returned "HTTP 403, 'Resource not accessible by integration'". Only `git push` printed the workflows reason. `--target main` (branch name, so the tip) succeeded. — [blinkbitcoin/shared-workflows#29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- **The refs API lists `workflows` in its permission requirements (Apr–May 2024).** `PATCH .../git/refs/v2` (Octokit `git.updateRef`, force-moving a tag) returned 403 "Resource not accessible by integration". The accepted-permissions header listed `contents=write` and `contents=write,workflows=write`. The reporter's conclusion: "moving a tag from SHA `a` to SHA `b` will 403 if `a..b` contains a change to `.github/workflows`", "The API seems to give a generic 403 only", and "PAT is the only solution". There was no staff answer. — [community discussion #116660](https://github.com/orgs/community/discussions/116660)
- **Fix chosen there: reserve the tag while the commit is still the tip.** The project created the tag at push time in the Prepare step and passed `--target` only if the tag doesn't exist yet. It avoided a GitHub App. — [blinkbitcoin/shared-workflows#29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- **Switched to `POST git/refs`, unverified (Oct 31, 2026).** The author reasoned that Release Please creates tags with GITHUB_TOKEN through the same API. The PR itself says it is "Not yet proven on a release that touches a workflow file". The fallback is an App token with `workflows`. — [adrianmross/pursuit#71](https://github.com/adrianmross/pursuit/pull/71)
- **Switched to `gh api -X POST repos/$REPO/git/refs` (Oct 14, 2026).** The author claims the ref "only points to an already existing commit". The result of the post-merge run is not shown. — [the78mole/cv#24](https://github.com/the78mole/cv/pull/24)
- **API probe that did not reproduce the failure (Oct 29, 2026).** The API created a tag with GITHUB_TOKEN, but the probe's own `git push` was *also* accepted ("didn't reproduce the refusal"). The reviewer says whether the API avoids the check in the failing case "is still untested". — [marktiderman/genesis#497](https://github.com/marktiderman/genesis/pull/497)
- **API path rejected without testing (Nov 2026).** One project rejected `git/tags` + `git/refs` partly because "whether GitHub applies the same check is unverified". — [NCodeGroup/project-template#653](https://github.com/NCodeGroup/project-template/issues/653)
- **Older positive report (2023).** One maintainer stopped using `git push` for floating tags and used `gh api` to create an annotated tag object and then a ref, with `contents: write` and no PAT, and reported it working. The exact workflow-diff conditions are unknown. This predates the reported Jan 2026 hardening. — [community discussion #26164](https://github.com/orgs/community/discussions/26164)
- **Other credentials that pass:** a GitHub App installation token with the Workflows permission, or a PAT with the `workflow` scope. Deploy keys over SSH are claimed to avoid the check (citing JuliaRegistries TagBot's README), but that evidence is indirect. — [sjawhar/pivot#585](https://github.com/sjawhar/pivot/pull/585); [blinkbitcoin#29 later commit "release token carries the workflows permission"](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- **Separate cause of 403:** since 2023, `POST /git/refs` needs explicit `contents: write`. Package-only permissions are no longer enough. — [GitHub changelog 2023-09-26](https://github.blog/changelog/2023-09-26-changes-to-token-permission-on-packages)

### Inferences
- Commit 8d5f40b on this branch (switching to `gh api .../git/refs` with `sha=$GITHUB_SHA`) probably does **not** fix the 0.9.0 failure mode. If master moves during the publish step with a workflow change, the API call will most likely fail too, with an opaque 403. If master does not move, the old `git push` would have worked anyway. (Medium-High)
- Fixes supported by the evidence:
  - **Create or reserve the tag first,** before the long publish step, so the commit is still the tip. A small race window remains if someone merges between checkout and tag creation. Deleting the tag on failure keeps things clean.
  - **Use credentials that have the workflows permission:** an App token or a PAT.
  - **Treat the refusal as recoverable:** tag manually or re-run after the branch state catches up.
  - **Avoid** `--target master` (branch name). It tags the moved tip, not the released commit. That is what happened to 0.9.0 (it points at e463432).
- The Releases API (`gh release create --target <sha>`, softprops/action-gh-release, ncipollo/release-action) creates the tag server-side if it is missing. Per blinkbitcoin it is subject to the same check, and Medium confidence carries over to those actions, which use the same endpoint. Release Please and Changesets "working" with GITHUB_TOKEN is consistent with this: they usually tag the tip or merge commit right after merge.

### Gaps
- I found no evidence either way for GraphQL `createRef`.
- I found no GitHub staff or docs statement on whether REST/GraphQL ref creation runs the workflow-file check.
- I found no issue in softprops/action-gh-release, ncipollo/release-action, mathieudutour/github-tag-action or anothrNick/github-tag-action that documents this specific refusal. The searches returned project-level reports only.

## Q3: Does lightweight vs annotated matter?

### Takeaway
I found no evidence that it matters. The check appears to be about the tree of the target commit, and an annotated tag object points at the same commit. Confidence: Low-Medium (absence of evidence).

### Cited Findings
- Lightweight `git push` tags have been refused ([#151442](https://github.com/orgs/community/discussions/151442), [blinkbitcoin#29](https://github.com/blinkbitcoin/shared-workflows/issues/29)). So have annotated `git tag -a` pushes ([NCodeGroup#653](https://github.com/NCodeGroup/project-template/issues/653) uses `Publish-Release.ps1` with signed annotated tags).
- The 2023 API success used an annotated tag object plus a ref, but under unknown workflow-diff conditions. — [#26164](https://github.com/orgs/community/discussions/26164)
- One project switched from annotated to lightweight while moving to the API (an incidental change), with success unverified. — [adrianmross/pursuit#71](https://github.com/adrianmross/pursuit/pull/71)

### Inferences
- Tag type is not a lever for avoiding the refusal. (Medium)

### Gaps
- I found no controlled test comparing annotated and lightweight tags under the failing condition.
