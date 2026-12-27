# Push Snuggle to GitHub

Repo: https://github.com/hate-u2/Kinetica

Each version has its own folder and branch:

| Folder | Branch | Minecraft | JDK |
|---|---|---|---|
| `Snuggle-26.3` | `26.3` | 26.3 | 25 |

Open one folder at a time in VS Code and use its terminal.

## Push Snuggle

```bash
git branch --show-current   # must say: main
```

If it doesn't say `main`, run `git switch main`, then check again.

```bash
git pull
git add .
git status
git commit -m "Updates to Snuggle vx.x.x"
git push
```
