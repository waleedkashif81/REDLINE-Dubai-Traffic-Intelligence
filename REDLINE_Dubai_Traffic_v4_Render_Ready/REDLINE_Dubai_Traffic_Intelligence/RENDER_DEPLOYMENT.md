# Deploying REDLINE on Render

This project includes a Dockerfile for deploying the Spring Boot application on Render.

## Render settings
- Create a **Web Service** and connect this GitHub repository.
- Select **Docker** as the runtime/environment.
- Set the Dockerfile path to `./Dockerfile` if asked.
- The service listens on Render's `PORT` environment variable.

## Dataset persistence
The default CSV path is `data/incidents.csv`. Render free web services use an ephemeral filesystem, so uploaded or changed CSV data can be lost when the service sleeps, restarts, or redeploys. For a demonstration that needs persistent CSV uploads, use a paid Render web service with a persistent disk mounted at `/var/data`, then set:

`REDLINE_CSV_PATH=/var/data/incidents.csv`

Do not upload private or personal information. Before making write/import/delete features available on a public URL, add authentication or otherwise restrict those operations.


## Recommended environment variables

- `REDLINE_ADMIN_KEY`: set a long, unique secret to protect import/add/delete actions.
- `REDLINE_CSV_PATH`: set to `/var/data/incidents.csv` if a persistent disk is mounted at `/var/data`.

If no admin key is configured, the app remains in open development mode and write operations are not protected. Configure the key before sharing a public deployment. If the hosting service has no persistent disk, do not rely on uploaded or edited CSV data surviving a restart.
