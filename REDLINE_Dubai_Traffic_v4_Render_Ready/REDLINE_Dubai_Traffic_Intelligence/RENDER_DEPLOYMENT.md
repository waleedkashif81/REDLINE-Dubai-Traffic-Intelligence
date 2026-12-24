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
