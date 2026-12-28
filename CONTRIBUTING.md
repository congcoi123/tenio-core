# Contributing
We are happy with your help in making the `TenIO` project better. Please read the guidelines for contributing bug reports and new code, or it might be hard for the community to help you with your issue or pull request.

## Project roles
### Reviewer
If you're having submit a pull request, you can assign a reviewer is any members below to review and merge your pull request.
- [Kong](https://github.com/congcoi123)

### Core Committer
The contributors with commit access and release to `TenIO` project. If you want to become a core committer please start writing Pull Requests.
- [Kong](https://github.com/congcoi123)

## Submitting pull requests
Once you've come up with a good design, go ahead and submit a pull request (PR). When submitting a PR, please follow these guidelines:
- Base all your work off of the `develop` branch. The `develop` branch is where active development happens. 
	- **Note:** We do not merge pull requests directly into master.
- Limit yourself to one feature or bug fix per pull request.
- Should include tests that prove your code works.
- Follow appropriate style for code contributions and commit messages.
- Be sure your author field in git is properly filled out with your full name and email address so we can credit you.

## Java conventions

- Use descriptive names, explicit imports, braces around control-flow bodies, four-space
  member indentation and eight-space continuation indentation for new code. Keep existing
  formatting consistent when changing an established class.
- Use documented constants for policy values, limits, timeouts, capacities, conversion factors,
  protocol field positions, and configuration identifiers. Keep constants with their owning
  type; equal numbers with different meanings should remain distinct. The production
  MagicNumber Checkstyle rule permits only idiomatic -1, 0, and 1, annotation values,
  and standard hash-code expressions. Test input data and independently specified expected
  results may remain literal; shared fixture timing and workload controls use named constants.
- Write meaningful JavaDocs for classes (including tests), public and protected members,
  record components and applicable exceptions. Document ownership, ordering, concurrency
  and failure contracts where relevant. Include `@since` for newly introduced APIs.
- Preserve the original license and copyright notices. Include the MIT header in new
  first-party Java source, including test classes.
- Run `mvn clean verify checkstyle:check` from the repository root before submitting a
  change. Include tests for behavioral changes. Do not publish unreleased coordinates.

## Commit conventions
`TenIO` is using [conventional commits](https://www.conventionalcommits.org), you can enter commit with the message:
```sh
type(scope): commit message
```

Example:
```sh
$ git commit -m "fix: could not find the configuration file"
```

##### Allowed `type` values:
- **feat** - new feature, not a new feature for build script.
- **fix** - bug fix, not a fix to a build script.
- **docs** - changes to the documentation.
- **meta** - formatting, missing semi colons, etc; no production code change.
- **refactor** - refactoring production code, eg. renaming a variable.
- **test** - adding missing tests, refactoring tests, no production code change.
- **chore** - updating grunt tasks etc, no production code change.
- **ci** - ci configure.
- **perf** - a code change that improves performance.
