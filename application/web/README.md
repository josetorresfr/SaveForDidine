# Website

The website, in React and TypeScript, built by Vite. Packaged as the `savefordidine-web` image by [`Dockerfile`](Dockerfile), whose build context is the root of the repository: nginx serves the website and sends the other addresses to the API, Keycloak and oauth2-proxy.

| Path | Contents |
|---|---|
| `src/` | Pages (library, groups, Trash, "My account", download), the themes of [`DESIGN.md`](../../DESIGN.md), the French and English texts in `locales/` |
| `nginx/` | `default.conf.template`: routes, sign-in check, limits; `security-headers.conf`: headers added to every answer |
| `index.html`, `vite.config.ts`, `package.json` | Entry page, build settings, dependencies |

## Commands

Needs Node.js 24.

```bash
npm ci
npm run lint
npm test
npm run build
```

To try it with the rest of the server, start the whole stack from [`deploy/`](../../deploy/README.md#on-a-development-pc).
