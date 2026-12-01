# Postman: Auth service

Requests for every endpoint of the Auth service, and the environment that goes with them.

| File | What it is |
|---|---|
| `Premisave_Auth_Service.postman_collection.json` | The requests of the Auth service |
| `Premisave_Auth_Local.postman_environment.json` | Its local environment |
| `premisave-backend.postman_collection.json` | Every service in one collection (with the Premisave Local environment below) |
| `premisave-local.postman_environment.json` | The environment of that collection |

## Use

1. In Postman choose Import and select the collection and its environment.
2. Select the **Premisave Auth Local** environment. `base_url` is `http://localhost:8080`: change it if your port differs.
3. Run **Authentication > Sign up**, **Verify email** and **Sign in (email and password)**. The script saves `token`; every request uses it.
4. Admin and staff requests use `admin_token`, `finance_token`, `operations_token` or `support_token`. Run **Sign in by role** first.

Ids that a request needs, such as `listing_id`, are collection variables: paste the id from an earlier answer once and every request that uses it picks it up.
Secrets (passwords, tokens, keys) are marked secret in the environment. Do not share an environment file that has them filled in.

## Keeping it up to date

Run this in the AI service repository, with all the service repositories next to it:

```
python3 tool/postman_sync.py            # shows what is missing
python3 tool/postman_sync.py --write    # adds a request for every endpoint that has none
```

Requests that exist are never changed. Add `--prune` to also remove requests whose endpoint no longer exists.
