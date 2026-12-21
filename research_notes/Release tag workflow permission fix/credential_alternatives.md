# Credential alternatives for pushing a release tag on a commit that touches .github/workflows

## Can GITHUB_TOKEN ever get a `workflows` permission?

### Takeaway
No. The `permissions:` key has no `workflows` scope (as of Dec 2026), and no repo or org setting adds one. Using the REST API instead of `git push` does not help either: `POST /repos/{owner}/{repo}/git/refs` (create a tag ref) and `POST /releases` are listed as needing the **Workflows** permission, so they fail the same way, with a generic 403.

### Cited Findings
- The `permissions:` key accepts exactly these scopes: actions, artifact-metadata, attestations, checks, code-quality, contents, copilot-requests, deployments, id-token, issues, discussions, packages, pages, pull-requests, security-events, statuses, vulnerability-alerts. There is no `workflows`. — [Workflow syntax docs](https://docs.github.com/en/actions/writing-workflows/workflow-syntax-for-github-actions)
- The GITHUB_TOKEN docs say that if you need more than the token can grant, you should "create a GitHub App and generate an installation access token within your workflow", or else create a PAT and store it as a secret. — [Automatic token authentication](https://docs.github.com/en/actions/security-for-github-actions/security-guides/automatic-token-authentication)
- The fine-grained permissions reference has a section "Repository permissions for 'Workflows'" that lists `PUT/DELETE /contents/{path}`, **`POST /git/refs`, `PATCH /git/refs/{ref}`, `POST /releases`, `PATCH /releases/{id}`**. `POST /git/refs` is also listed under Contents. Endpoints marked this way need more than one permission when workflow files are involved. — [Permissions for fine-grained PATs](https://docs.github.com/en/rest/authentication/permissions-required-for-fine-grained-personal-access-tokens)
- Community report (May 2024): moving a tag with `git.updateRef` and GITHUB_TOKEN (`contents: write`) returned a 403 "Resource not accessible by integration" because the diff between the old and new tag targets included `.github/workflows` changes. `git push` gave the clearer "refusing to allow…" message. A PAT was the only fix found. — [community discussion #116660](https://github.com/orgs/community/discussions/116660)
- Community responders say this is by design: `actions: write` plus `contents: write` does not help, and the workflows permission "isn't currently configurable" for GITHUB_TOKEN. — [community discussion #35410](https://github.com/orgs/community/discussions/35410); [konadu.dev write-up](https://konadu.dev/github-actions-checkout-token-workflow-files-permission-denied)
- Pushing tags on older commits with a bot token hits the same "refusing to allow a bot to create or update workflow" error, even though the push only adds a tag. — [github.community thread (archived)](https://github.community/t/refusing-to-allow-a-bot-to-create-or-update-workflow-when-pushing-tags-on-older-commits/17786)

### Inferences
- **Directly relevant to commit 8d5f40b ("Create release tag via GitHub API instead of git push"):** creating the tag via `POST /git/refs` with GITHUB_TOKEN will most likely fail the same way (a 403 instead of the readable git error) whenever the tagged commit brings in workflow changes. Creating a GitHub Release with `target_commitish`, which creates the tag implicitly, is also listed under Workflows. The API switch does not avoid the check; only a different credential does.
- The check seems to apply to the commits a ref update "introduces". For a new tag, which base GitHub compares against (previous tag? default branch? nothing?) is not documented. In practice, tagging commits that change workflow files and have not been "seen" through a credential with workflow rights is enough to trigger it.

### Gaps
- No official docs page explains the "refusing to allow a GitHub App to create or update workflow" check or how it computes the diff for a brand-new tag ref.
- No 2024–2026 changelog entry was found that adds a workflows scope to GITHUB_TOKEN.

## Fine-grained PAT (Contents: write + Workflows: write)

### Takeaway
This works, can be scoped to a single repo, and is the simplest fix. Its downside is that it is tied to Gustav's user account and has an expiry he has to rotate (or "no expiry", which is allowed but discouraged). Tags pushed with it trigger other workflows.

### Cited Findings
- Recommended permissions: "Contents: read/write plus Workflows: read/write on just the target repos." — [konadu.dev](https://konadu.dev/github-actions-checkout-token-workflow-files-permission-denied)
- The `POST /git/refs` and `PATCH /git/refs` endpoints are listed under both Contents (write) and Workflows (write). — [Permissions for fine-grained PATs](https://docs.github.com/en/rest/authentication/permissions-required-for-fine-grained-personal-access-tokens)
- Fine-grained tokens can expire or never expire. "Infinite lifetimes are allowed but may be blocked" by an org or enterprise policy. URL pre-fill accepts `expires_in` from 1 to 366 days or `none`, and the default is 30 days. GitHub removes tokens unused for a year. — [Managing PATs](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
- A fine-grained token covers one owner's resources and can be limited to specific repositories. GitHub recommends fine-grained tokens over classic ones "whenever possible". — [Managing PATs](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
- Workflows triggered by a PAT or App token do create new runs (see the trigger section below). — [Triggering a workflow](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)
- Usage pattern: pass the token to `actions/checkout` through `token:` so `git push` uses it, or call the API with it (`GH_TOKEN`/`github-token`). Community advice for this error also suggests disabling persisted credentials so the default token isn't reused for the push. — [create-github-app-token README](https://github.com/actions/create-github-app-token); [github.community thread](https://github.community/t/refusing-to-allow-a-bot-to-create-or-update-workflow-when-pushing-tags-on-older-commits/17786)

### Inferences
- For a one-person repo, a fine-grained PAT with only `track`, Contents: RW, Workflows: RW (and Metadata: R, which is mandatory), stored as an environment secret in `release`, is the lowest-effort fix that works. The tag will be attributed to Gustav.
- Anyone who can run the `release` environment job can use the token to rewrite workflows in that repo. The blast radius is one repo.

### Gaps
- I did not confirm on the PAT docs page whether GitHub now enforces a maximum lifetime for personal-account fine-grained PATs (the 366-day figure is the pre-fill range; "no expiry" is still listed as allowed).

## Classic PAT with `workflow` scope

### Takeaway
This works, but it is the broadest option. `workflow` requires `repo`, which gives access to every repo Gustav can reach. Not recommended when a fine-grained PAT or App is available.

### Cited Findings
- Help pages for third-party tools tell users to create a classic PAT with the `repo` and `workflow` scopes to get past this error. — [Panther help](https://help.panther.com/articles/4811865376-when-trying-to-sync-panther-analysis-i-see-the-github-error-failed-to-push-some-refs); [Databricks KB](https://kb.databricks.com/en_US/dev-tools/unable-to-push-github-actions-workflows-from-a-databricks-repository)
- A classic token "can access every repository you can access, including all personal repositories and all repositories in organizations you belong to"; GitHub calls classic tokens less secure. — [Managing PATs](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)
- peter-evans/create-pull-request calls a classic PAT "the standard workaround and recommended by GitHub" for triggering workflows, and says deploy keys are "arguably more secure than using a Classic PAT". — [create-pull-request concepts](https://github.com/peter-evans/create-pull-request/blob/main/docs/concepts-guidelines.md)

### Inferences
- If leaked, a classic PAT with `repo`+`workflow` lets an attacker plant malicious workflows in all of Gustav's repos. That is a poor trade-off for tagging one repo.

### Gaps
- None material.

## GitHub App token via actions/create-github-app-token (`permission-workflows: write`)

### Takeaway
This is the most secure option over time: tokens last one hour, are scoped to the repo and the permissions requested, are tied to a bot rather than a user, and the private key never expires. Setup is the heaviest (register an App, install it, store the key). Tags pushed with it trigger other workflows. A newer OIDC mode removes the private key, but only for org-owned private apps.

### Cited Findings
- Setup: register a GitHub App, store its Client ID as a variable, and store the private key as a secret (or use GitHub Actions OIDC with `id-token: write`). — [create-github-app-token README](https://github.com/actions/create-github-app-token)
- `permission-workflows` input: "The level of permission to grant the access token to update GitHub Actions workflow files. Can be set to 'write'." The action runs on `node24`. — [action.yml](https://raw.githubusercontent.com/actions/create-github-app-token/main/action.yml)
- OIDC mode: if `private-key` is omitted, the action authenticates via GitHub Actions OIDC, which requires `client-id` and `id-token: write`, and "a private app owned by the workflow repository's organization". — [action.yml](https://raw.githubusercontent.com/actions/create-github-app-token/main/action.yml)
- By default the token inherits all of the installation's permissions. Requesting a permission the installation lacks errors. If `owner` and `repositories` are both empty, the token covers only the current repo. — [README](https://github.com/actions/create-github-app-token)
- Tokens expire after 1 hour and are revoked in the action's post step unless `skip-token-revoke` is set. — [README](https://github.com/actions/create-github-app-token)
- Push recipe: pass the token to `actions/checkout` via `token:` with `persist-credentials: false`, set the git user to `<app-slug>[bot]` and `<id>+<app-slug>[bot]@users.noreply.github.com`, and run `gh auth setup-git`. — [README](https://github.com/actions/create-github-app-token)
- The App must have "Workflows: Read & write" in its repository permissions. After a permission change, the installation owner must accept the new permission. — [create-pull-request concepts](https://github.com/peter-evans/create-pull-request/blob/main/docs/concepts-guidelines.md); [Railway thread](https://station.railway.com/questions/git-push-fail-9c663dd0)
- App tokens "will trigger both `on: push` and `on: pull_request` workflows". — [create-pull-request concepts](https://github.com/peter-evans/create-pull-request/blob/main/docs/concepts-guidelines.md)
- Known issue: v2.1.4 users reported the workflows error coming back (pinning to v2.1.1 fixed it). The maintainer could not reproduce, and the issue was closed as stale. — [issue #301](https://github.com/actions/create-github-app-token/issues/301)

### Inferences
- Gustav's repo is personal (`gustavkarlsson/track`), not an org, so OIDC mode does not apply. A private key secret is needed.
- Setup takes about 10–15 minutes (create the App on the personal account, set Contents RW + Workflows RW, install it only on `track`, generate the key, add the Client ID and key to the `release` environment).
- A leaked private key is long-lived, but it is limited to the App's installation repos and permissions, and can be rotated in App settings.
- An App can also be added to a ruleset bypass list, which matters if tag rulesets are added later.

### Gaps
- I did not verify whether issue #301 was a real regression or a misconfiguration.

## Deploy key (SSH, write access) via actions/checkout `ssh-key`

### Takeaway
Deploy keys are repo-scoped, never expire, and pushes made with them trigger `on: push` workflows. **No authoritative evidence was found on whether a deploy-key push passes the workflows check.** The check targets "GitHub Apps"/bots, and docs say a write deploy key can do what an org admin can, so it plausibly passes. This is unconfirmed and should be tested before relying on it. It only works for `git push` over SSH, not REST API calls.

### Cited Findings
- "Deploy keys with write access can perform the same actions as an organization member with admin access." — [Managing deploy keys](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys)
- Cons: "Deploy keys only grant access to a single repository"; "usually not protected by a passphrase"; "credentials that don't have an expiry date"; "aren't linked directly to organization membership." — [Managing deploy keys](https://docs.github.com/en/authentication/connecting-to-github-with-ssh/managing-deploy-keys)
- "Allowing the action to push with a configured deploy key will trigger `on: push` workflows", and only `on: push` ones. Deploy keys cannot be used with commit signature verification for bots. — [create-pull-request concepts](https://github.com/peter-evans/create-pull-request/blob/main/docs/concepts-guidelines.md)
- A Medium post that uses a deploy key to trigger workflows claims "A Deploy Key does not have any GitHub imposed restrictions" (about 2022, not authoritative). — [Medium](https://medium.com/prompt/trigger-another-github-workflow-without-using-a-personal-access-token-f594c21373ef)
- A GitHub issue asking exactly whether a release workflow can push with a deploy key to get around this has been deleted, so no answer is available. — [setdef/Fledge #74](https://github.com/setdef/Fledge/issues/74)
- The rulesets docs list roles, teams, GitHub Apps and Dependabot as bypass actors and do not mention deploy keys. — [Creating rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/creating-rulesets-for-a-repository)

### Inferences
- If it works, a deploy key is the cheapest secure-ish option. Steps: `ssh-keygen`, add the public key as a write deploy key, store the private key as a `release` environment secret, run `actions/checkout` with `ssh-key:`, then `git push origin <tag>`. The key never expires, so rotate it manually.
- This would mean undoing the API approach in 8d5f40b and going back to `git push`.
- Pushing a tag with a deploy key would also trigger `on: push: tags` workflows (unlike GITHUB_TOKEN).

### Gaps
- No primary source confirms or denies that deploy-key pushes bypass the "workflows" check. It needs an empirical test, for example pushing a tag onto a commit that changes `.github/workflows` from a throwaway branch.

## Rulesets and tag protection

### Takeaway
None of this applies today unless Gustav adds tag rulesets. If he does, the pushing credential must be allowed: Apps and roles can be bypass actors, and a PAT acts as Gustav (admin).

### Cited Findings
- Bypass actors: repository admins/org owners, maintain/write roles, teams, GitHub Apps, Dependabot. Tag rulesets control "who can delete or rename a tag". — [Creating rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/creating-rulesets-for-a-repository)

### Inferences
- A PAT inherits Gustav's admin bypass. An App needs explicit listing. Deploy keys aren't listed as bypass actors in the docs (unverified).

### Gaps
- I did not fetch the "Available rules for rulesets" page for tag creation restrictions.

## Do tags pushed with each credential trigger other workflows?

### Takeaway
GITHUB_TOKEN: no (except `workflow_dispatch`/`repository_dispatch`, and PR runs in an approval-required state). PAT: yes. App token: yes. Deploy key: yes for `on: push`.

### Cited Findings
- "events triggered by the `GITHUB_TOKEN` will not create a new workflow run"; "`workflow_dispatch` and `repository_dispatch` events always create workflow runs". PRs created or updated with GITHUB_TOKEN now create runs "in an **approval-required** state", which is a newer behavior. — [Triggering a workflow](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)
- "you can use a GitHub App installation access token or a personal access token instead of `GITHUB_TOKEN`" to trigger workflows. — [Triggering a workflow](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)
- Deploy-key pushes trigger `on: push` workflows. — [create-pull-request concepts](https://github.com/peter-evans/create-pull-request/blob/main/docs/concepts-guidelines.md)
- Tags pushed with GITHUB_TOKEN not triggering `on: push: tags` is a long-standing user complaint, confirmed as by design. — [community discussion #16244](https://github.com/orgs/community/discussions/16244); [#27194](https://github.com/orgs/community/discussions/27194)

### Inferences
- For `track`, triggering is irrelevant unless some workflow listens on `push: tags`. If one does, switching away from GITHUB_TOKEN will start firing it. Check for recursion (the release workflow is `workflow_dispatch`, so there is no loop).

### Gaps
- None material.

## Storing the credential as an environment secret

### Takeaway
Put the PAT, App key, or deploy key in the existing `release` environment, not in repo secrets. Only the job that declares `environment: release` can read it. For public repos on the Free plan, add required reviewers and deployment branch/tag rules (restrict to `master`).

### Cited Findings
- "Secrets stored in an environment are only available to workflow jobs that reference the environment." With required reviewers, a job "cannot access environment secrets until one of the required reviewers approves it". — [Deployments and environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)
- Up to 6 required reviewers, and one approval is enough. "Prevent self-review" blocks the person who started the run from approving it, which would lock out a solo maintainer, so leave it off. — [Deployments and environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)
- Deployment branch/tag rules: "Only branches and tags that match your specified name patterns can deploy to the environment." — [Deployments and environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)
- On GitHub Free, environment secrets and required reviewers are only available in public repos. Deployment branches and tags are available for all public repos. — [Deployments and environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)

### Inferences
- Restricting `release` to `master` stops a feature branch with an edited workflow from getting the secret. That is the main protection, because the credential can rewrite workflows.
- Comparison summary for a solo maintainer:
  | Option | Setup | Passes workflows check | Scope / risk | Rotation | Triggers workflows |
  |---|---|---|---|---|---|
  | GITHUB_TOKEN (git push or API) | none | **No** | job-scoped | auto | No |
  | Fine-grained PAT (Contents+Workflows RW, 1 repo) | low | Yes (documented permission) | 1 repo, acts as Gustav | expiry up to "none"; rotate | Yes |
  | Classic PAT (`repo`+`workflow`) | low | Yes | all of Gustav's repos | optional expiry | Yes |
  | GitHub App token | medium | Yes (`permission-workflows: write`) | installed repos, 1h tokens, bot identity | private key doesn't expire; tokens short-lived | Yes |
  | Deploy key (write) | low | **Unconfirmed**; needs testing | 1 repo, admin-equivalent via git | never expires | Yes (`on: push`) |

### Gaps
- None beyond those listed above.
