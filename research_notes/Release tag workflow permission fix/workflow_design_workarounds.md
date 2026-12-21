# Workflow-design workarounds for GITHUB_TOKEN tag creation refused on workflow-file changes

Context check (from this repo, verified with `gh`/`git`): the failed 0.9.0 run (run 50803327020) was dispatched on `master` at headSha `3a279a6` (2026-12-21T12:43:51Z). PR #17 (commit `e463432`, which edits `.github/workflows/verify.yml`) was merged into master at 12:46:06Z. The `git push origin --tags` ran at 12:46:10Z, four seconds later, and was rejected with "refusing to allow a GitHub App to create or update workflow `.github/workflows/verify.yml` without `workflows` permission". The tagged commit `3a279a6` did not itself change verify.yml. Its verify.yml differed from the master tip at the moment of the push. This matches the mechanism below exactly.

## Q1: What is the mechanism, and does creating the tag via the REST/Releases API avoid it?

### Takeaway
No, not reliably. Several independent reports from 2026 say GitHub refuses any new ref (tag, branch, or release target) that GITHUB_TOKEN creates when the target commit's `.github/workflows/*` differ from the default branch's current tip. This holds for `git push`, `POST /git/refs` and `gh release create --target <sha>` alike. Over the API the error shows up as a generic `403 Resource not accessible by integration`. The current branch's fix (commit 8d5f40b, `gh api .../git/refs` with `$GITHUB_SHA`) would most likely have failed the same way in the 0.9.0 scenario.

### Cited Findings
- GITHUB_TOKEN cannot be given a `workflows` permission. The documented `permissions:` keys are actions, artifact-metadata, attestations, checks, code-quality, contents, copilot-requests, deployments, discussions, id-token, issues, packages, pages, pull-requests, security-events, statuses and vulnerability-alerts, with no `workflows` key — [GitHub Docs: workflow syntax](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax). Cycode also describes GITHUB_TOKEN as unable to receive "workflow" scope by design — [Cycode](https://cycode.com/blog/cycode-discovers-a-vulnerability-in-github-api-authorization-cve-2022-46258/)
- FLUJO (Dec 9, 2026) published v3.49.5 to npm, then failed to tag it with `gh api repos/.../git/refs --method POST` → "gh: Resource not accessible by integration (HTTP 403)". The job had `contents: write` and there was no tag ruleset. A fork test found that tags at main, or at any commit with the same workflow files, were created, while tags at older *or newer* commits with different workflow files were refused, and so were a branch and a release at that commit. In the maintainer's words: "The commit's age is not the cause; different workflow files are." Releases 3.49.3 and 3.49.4 had succeeded because main's workflows had not changed mid-run — [FLUJO #1683](https://github.com/mario-andreschak/FLUJO/issues/1683)
- blinkbitcoin/shared-workflows (Sep 19, 2026): `gh release create --target <sha>`, `POST git/refs` and `git push refs/tags/...` all failed for some main commits and succeeded for others. `--target main` (by branch name) worked. Adding token permissions changed nothing, and rulesets and branch protection were ruled out. The stated mechanism is that GitHub treats a new tag as "creating" the workflow files in its commit, compared against the default branch's current tip — [blinkbitcoin/shared-workflows #29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- More 2026 reports of the same pattern: "Release job gets stuck with 403 when a workflow change merges during a release" — [copier-pyproject #332](https://github.com/hasansezertasan/copier-pyproject/issues/332); "tag at a queue-batched merge that changes workflows is refused (403)" — [opencharly/.github #501](https://github.com/opencharly/.github/issues/501); a PR moving tag writes to a bot token "because GITHUB_TOKEN has no workflows permission" — [a11ign PR #4157](https://github.com/a11ign/a11ign/pull/4157); hypershift adding a workflows permission path for tag creation — [openshift/hypershift PR #9877](https://github.com/openshift/hypershift/pull/9877) (I only saw the search-result titles of these four, not their full text)
- Older behavior (2020): moving a tag to an older commit was refused with "refusing to allow a bot to create or update workflow". In 2023 the original poster reported that switching to the REST API (`git/tags` + `git/refs` via `gh api`) worked for them — [community discussion #26164](https://github.com/orgs/community/discussions/26164). This is the main report in favor of the API route. It fits the mechanism if their workflow files matched the default-branch tip at the time; it does not show that the API bypasses the check.
- A community user observed that a token limited to contents:write "can ONLY tag the head commit" (via search summary, not verified in full) — [community discussion #121022](https://github.com/orgs/community/discussions/121022)

### Inferences
- The check compares workflow files with the default-branch tip at the moment the ref is created. It does not look at what the tagged commit changed. So any flow where GITHUB_TOKEN creates a tag at a pinned SHA has a race window: it fails whenever a workflow-touching commit lands on master between dispatch and tagging. That is what happened with 0.9.0, where the release took about 2.5 minutes.
- The API change in 8d5f40b only helps if the API path is exempt, and the 2026 evidence says it is not. Most runs will pass because master usually doesn't move, but that is also why the old `git push` usually worked.
- None of this is in GitHub's official docs. The mechanism is inferred from consistent user reports, including one controlled fork test.

### Gaps
- No official GitHub documentation or staff statement describes the "compare to default-branch tip" rule.
- It is unconfirmed whether the comparison covers only the default branch or also the branch the workflow was dispatched from.

## Q2: How do popular release tools and JVM projects create tags, and do they hit this?

### Takeaway
Most tools tag through GITHUB_TOKEN at the commit that triggered the run, which is usually the branch tip, so they rarely hit the race. None of them document a fix with GITHUB_TOKEN alone, and where the error comes up, the advice is a PAT or a GitHub App token. Popular Kotlin/JVM libraries using vanniktech's plugin avoid creating tags in CI altogether: the maintainer pushes a tag and that push triggers publishing.

### Cited Findings
- vanniktech/gradle-maven-publish-plugin publishes itself from `on: push: tags: ['**']`, sets `ORG_GRADLE_PROJECT_VERSION_NAME=${{ github.ref_name }}`, then runs `./gradlew publishToMavenCentral` and creates a GitHub release with `contents: write` — [publish-release.yml](https://github.com/vanniktech/gradle-maven-publish-plugin/blob/main/.github/workflows/publish-release.yml) (read via `gh api`)
- cashapp/turbine: `on: push: tags: ['**']` → `./gradlew publish` with the vanniktech plugin's env vars, then `ncipollo/release-action` creates the GitHub Release for the already-existing tag. RELEASING.md has the maintainer commit "Prepare version X.Y.Z", run `git tag -am "Version X.Y.Z" X.Y.Z` locally, and push — [release.yaml](https://github.com/cashapp/turbine/blob/trunk/.github/workflows/release.yaml), [RELEASING.md](https://github.com/cashapp/turbine/blob/trunk/RELEASING.md)
- square/okhttp also publishes from `on: push: tags: ['**']` — [publish.yml](https://github.com/square/okhttp/blob/master/.github/workflows/publish.yml)
- The vanniktech plugin's Central docs show no CI workflow and give no tagging guidance, only Gradle commands such as `./gradlew publishToMavenCentral` — [vanniktech docs: Maven Central](https://vanniktech.github.io/gradle-maven-publish-plugin/central/)
- release-please creates releases through the GitHub "Create a release" API, and its `sha` output is the "SHA that a GitHub release was tagged at". It needs contents/issues/pull-requests write. It recommends a PAT only so that release PRs trigger CI, and does not mention the workflows issue — [release-please-action README](https://github.com/googleapis/release-please-action). A release-please issue hit the 403 when the action tried to update a file under `.github/workflows`, and the advice was not to update workflow files via release-please — [release-please-action #938](https://www.github.com/googleapis/release-please-action/issues/938)
- semantic-release: users who hit "refusing to allow a GitHub App to create or update workflow" switched to `actions/create-github-app-token` (search summary; no semantic-release doc addresses it) — [create-github-app-token #301](https://github.com/actions/create-github-app-token/issues/301), [semantic-release discussion #2707](https://github.com/semantic-release/semantic-release/discussions/2707)
- JReleaser documents passing a separate PAT via `JRELEASER_GITHUB_TOKEN` — [JReleaser GitHub Actions guide](https://jreleaser.org/guide/latest/continuous-integration/github-actions.html). A JReleaser issue reports a PAT without `workflow` scope silently failing to push a commit while JReleaser still reported success — [jreleaser #1582](https://www.github.com/jreleaser/jreleaser/issues/1582)

### Inferences
- release-please, semantic-release and changesets usually run on `push` to main and tag the commit that was just pushed, which is normally the tip, so the window is small but not zero. Batched merge queues and concurrent merges are where reports cluster (opencharly #501).
- The tag-push pattern is the established convention in the JVM/vanniktech world and avoids the problem entirely, because the tag is created with the maintainer's own credentials.

### Gaps
- I did not check changesets' or softprops/action-gh-release's issue trackers in depth for this exact error.
- I found no Gradle release plugin (for example researchgate/gradle-release) guidance on this specific issue.

## Q3: Which alternative flows avoid it, and what are the trade-offs for a solo maintainer?

### Takeaway
The most reliable option without new credentials is to stop creating the tag in CI. Either the maintainer pushes the tag (`on: push: tags`, with the version taken from `github.ref_name`), or the maintainer creates a GitHub Release in the UI or CLI (`on: release: types: [published]`). Keeping workflow_dispatch means accepting a race, which can be reduced with a fail-fast tip check or tag-first ordering but not eliminated.

### Cited Findings
- `push` runs "when you push a commit or tag". Tag events are not created "when more than three tags are pushed at once" — [GitHub Docs: events](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)
- The `release` event can run a workflow when a release is `published` — [GitHub Docs: events](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)
- Events triggered by GITHUB_TOKEN, other than `workflow_dispatch` and `repository_dispatch`, "do not create workflow runs at all" — [GitHub Docs: events](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows). So a tag created by GITHUB_TOKEN can never chain into an `on: push: tags` workflow. The tag must come from a human or a PAT/App.
- blinkbitcoin's pure-Actions fix was "reserve-tag": create the tag at push time while the commit is still the tip, and delete it if later gates fail. A residual case was left open: re-runs at old tags can still fail — [blinkbitcoin #29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- FLUJO's fallback without a token: try the tag once, never retry, and on 403 open an assigned issue containing the exact manual command — [FLUJO #1683](https://github.com/mario-andreschak/FLUJO/issues/1683)
- Reverting the workflow change on main let the next default-token run succeed (search summary of reports) — [blinkbitcoin #29](https://github.com/blinkbitcoin/shared-workflows/issues/29)

### Inferences (trade-offs)
- **A. The maintainer pushes the tag (`git tag X.Y.Z && git push origin X.Y.Z`) and an `on: push: tags` workflow publishes.** This is the vanniktech, turbine and okhttp pattern. No race, no extra secrets, and the version comes from `github.ref_name`, so the workflow_dispatch input goes away. Downsides: a tag can exist for a failed publish (fix the problem, delete the tag, re-tag), and the maintainer has to tag the right commit locally. The push uses the user's own credentials. SSH is unaffected. HTTPS with a PAT or OAuth token needs that token to have `workflow` scope if the tagged commit's workflows differ from master's tip (inferred from the PAT variant of this error in [discussion #26254](https://github.com/orgs/community/discussions/26254)). A tag protection ruleset can restrict who may create version tags.
- **B. The maintainer creates a GitHub Release in the UI or with `gh release create X.Y.Z --target master`, and `on: release: published` publishes.** The tag is created by the user, not GITHUB_TOKEN, so the check does not apply to the workflow. The UI is convenient for a solo maintainer and keeps release notes in one place. Same partial-failure profile as A. The Release exists even if publishing fails, but it can be deleted or marked as such.
- **C. Keep workflow_dispatch and tag first, right after checkout, at `$GITHUB_SHA`, then publish (blinkbitcoin's "reserve-tag").** This shrinks the window from minutes to seconds, but a merge between dispatch and the tag step still fails it. The failure then happens *before* anything irreversible, which is the important part. On publish failure, delete the tag with `gh api -X DELETE repos/$REPO/git/refs/tags/$VERSION`.
- **D. Keep workflow_dispatch and add a precondition such as "refuse unless `$GITHUB_SHA` == current master tip".** A cheap guard that does not close the race by itself. It pairs well with C.
- **E. Tag by branch name (`--target master`).** Avoids the 403 but can tag a different commit than the one built, which is a correctness bug. Not recommended.
- **F. Only release commits that don't touch workflows, or avoid merging workflow PRs during a release.** For a solo maintainer, "don't merge while a release runs" is easy to follow. 0.9.0 failed precisely because PR #17 was merged mid-release. Still a convention, not a guarantee.
- For a solo maintainer with no wish to manage PAT/App secrets, A (or B) is the lowest-maintenance and fully reliable choice. C+D keeps the current UX with a small residual risk and a safe failure mode.

### Gaps
- I did not directly verify whether tag creation through the web UI's Release form is subject to the same check for users. User-authored actions are not GitHub App tokens, so they shouldn't be, and no reports of UI failures turned up.

## Q4: Does order matter (publish→tag vs tag→publish), and how are partial failures handled?

### Takeaway
Yes. Maven Central releases are immutable and git tags are not, so the irreversible step should come last. Tag first (or let the tag trigger publishing), then publish. The current order (publish, then tag) produces the worst partial failure: an artifact on Central with no tag, which is exactly what happened with 0.9.0.

### Cited Findings
- FLUJO's current order is publish to npm, then tag, and it produced "published but untagged" releases. Tagging right after checks pass was rejected because "the tag could name a version npm never receives". Their mitigation is a single assigned issue with the manual command — [FLUJO #1683](https://github.com/mario-andreschak/FLUJO/issues/1683)
- blinkbitcoin chose to reserve the tag first and delete it on gate failure — [blinkbitcoin #29](https://github.com/blinkbitcoin/shared-workflows/issues/29)
- The tag-push projects (vanniktech, turbine, okhttp) tag first by construction and create the GitHub Release only after a successful publish — [vanniktech publish-release.yml](https://github.com/vanniktech/gradle-maven-publish-plugin/blob/main/.github/workflows/publish-release.yml), [turbine release.yaml](https://github.com/cashapp/turbine/blob/trunk/.github/workflows/release.yaml)

### Inferences
- With tag first, publish failing leaves only a dangling tag, which can be deleted and recreated. With publish first, tag failing leaves a published version that can never be re-published, so the fix is a manual tag. That fix is easy, though: `git tag 0.9.0 3a279a6 && git push origin 0.9.0` from the maintainer's machine. It is the immediate remedy for 0.9.0, if its tag is still missing.
- With publish→tag kept, the tag step should at least fail loudly and print the exact manual command, and ideally use `if: always()`-style reporting so it's clear the artifact did ship.

### Gaps
- I did not verify whether the 0.9.0 artifact is on Maven Central or whether the 0.9.0 tag has since been created manually. Another workstream covers this.
