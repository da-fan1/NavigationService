# NavigationService

A hands-on project for building a small navigation backend from
[OpenStreetMap](https://www.openstreetmap.org/) (OSM) data:

1. turn raw OSM road data into a routable **navigation graph** (protobuf),
2. package the converter as a **Docker** image that runs on any platform,
3. convert many cities **in parallel on Kubernetes**,
4. serve shortest-path queries from a Spring Boot REST API.

The repository is a scaffold: the infrastructure is in place, and the core
pieces are left as exercises marked `TODO` in the code.

| Milestone | You build | Checkpoint |
|---|---|---|
| [M1 – Graph + GeoJSON](#milestone-1--build-the-graph-and-view-it-as-geojson) | `OsmGraphBuilder.build()` | 21 unit tests pass; the road network renders on geojson.io |
| [M2 – Docker + S3](#milestone-2--run-the-converter-in-docker-and-upload-to-s3) | `S3Uploader` | The container exits with code 0 and `maps/<city>/<version>.pb` appears in S3 |
| [M3 – Kubernetes (minikube)](#milestone-3--convert-many-cities-in-parallel-on-kubernetes-minikube) | `RegionResolver`, `OsmInputFetcher`, `job-indexed.yaml` | One Pod per city completes; every city has a new `maps/<city>/<version>.pb` in S3 |
| [Bonus – Amazon EKS](#bonus--run-the-indexed-job-on-amazon-eks) | Your own EKS cluster | Same Job, on AWS, without static keys |
| [M4 – Routing (preview)](#milestone-4-preview--navigation-service) | Dijkstra / A* in `navigation-service` | Coming next |

Every run writes a new version: the key is
`maps/<city>/<yyyyMMdd'T'HHmmss'Z'>.pb` (UTC build time), so older graphs are
kept and the latest one is the last key under `maps/<city>/`.

## End goal

After M1–M3, converting every city into a `NavigationGraph` is a handful of
commands against a running minikube cluster:

```bash
./scripts/fetch-osm.sh --upload "s3://$BUCKET/raw/"                      # 1. raw OSM per city → S3
minikube image build -t map-converter:latest -f map-converter/Dockerfile .   # 2. image inside the cluster
kubectl apply -f map-converter/k8s/namespace.yaml \
              -f map-converter/k8s/configmap.yaml                         # 3. bucket + list of cities
kubectl -n navigation create secret generic aws-credentials \
  --from-literal=AWS_ACCESS_KEY_ID=… --from-literal=AWS_SECRET_ACCESS_KEY=…
kubectl apply -f map-converter/k8s/job-indexed.yaml                       # 4. one Pod per city, in parallel
kubectl -n navigation wait --for=condition=complete job/map-converter-cities --timeout=15m
aws s3 ls "s3://$BUCKET/maps/" --recursive                                # one new .pb per city
```

The one-time setup behind these commands (the S3 bucket, the IAM user and the
`CONVERTER_S3_BUCKET` value in `configmap.yaml`) is done in M2 and M3, Step 2.
See [Run it again / add a city](#run-it-again--add-a-city) for re-runs.

---

## Repository layout

```
NavigationService/
├── navigation-core/             # shared library (no Spring dependency)
│   ├── src/main/proto/map_data.proto       # NavigationGraph / Node / Edge (protobuf)
│   └── src/main/java/com/navigation/core/
│       ├── osm/OsmXmlParser.java           # SAX streaming parser for .osm XML
│       ├── osm/OsmGraphBuilder.java        # M1 TODO: OSM elements → NavigationGraph
│       └── export/GraphToGeoJson.java      # NavigationGraph → GeoJSON
│
├── map-converter/               # batch task: OSM → NavigationGraph → S3
│   ├── Dockerfile
│   ├── docker-compose.yml       # local / EC2 run (reads map-converter/.env)
│   ├── .env.example
│   ├── k8s/
│   │   ├── namespace.yaml
│   │   ├── configmap.yaml       # bucket settings + list of regions
│   │   ├── job-single.yaml      # one city, input from the minikube node
│   │   └── job-indexed.yaml     # M3 TODO: all cities in parallel, input from S3
│   └── src/main/java/com/navigation/converter/
│       ├── task/MapConversionTask.java     # resolve region → fetch → convert → upload
│       ├── task/RegionResolver.java        # M3 TODO: JOB_COMPLETION_INDEX → region
│       ├── osm/OsmInputFetcher.java        # M3 TODO: download s3://… input
│       ├── osm/OsmToGraphConverter.java
│       └── s3/S3Uploader.java              # M2 TODO: HeadBucket + PutObject
│
├── navigation-service/          # Spring Boot REST API (M4)
│
├── scripts/
│   ├── fetch-osm.sh             # download city road networks (Overpass API)
│   ├── run-tests.sh             # navigation-core unit / integration tests
│   ├── export-geojson.sh        # .osm → .geojson for visualisation
│   └── deploy-ec2.sh            # optional: build + run the converter on EC2
│
├── output/navigation-graph.geojson   # reference GeoJSON (lower Manhattan)
├── mvnw / mvnw.cmd              # Maven wrapper (downloads Maven 3.9.6 on first run)
└── pom.xml                      # parent POM
```

---

## Prerequisites

| Tool | Needed for | Install |
|---|---|---|
| JDK 21 | all milestones | macOS: `brew install openjdk@21` · Ubuntu: `sudo apt install openjdk-21-jdk` · or [SDKMAN](https://sdkman.io/): `sdk install java 21-tem` |
| Docker Desktop / Docker Engine with Compose ≥ 2.24 | M2, M3 | [docs.docker.com/get-docker](https://docs.docker.com/get-docker/) |
| AWS account + AWS CLI v2 | M2, M3 | [AWS CLI install guide](https://docs.aws.amazon.com/cli/latest/userguide/getting-started-install.html) |
| minikube + kubectl | M3 | [minikube start](https://minikube.sigs.k8s.io/docs/start/) · [kubectl](https://kubernetes.io/docs/tasks/tools/) |
| eksctl | Bonus | [eksctl.io](https://eksctl.io/installation/) |

Notes:

- `./mvnw` finds Java via `JAVA_HOME`, then `/usr/libexec/java_home`, Homebrew and
  SDKMAN, so on macOS a Homebrew install works without further setup. Elsewhere,
  set `JAVA_HOME` if `java -version` does not print 21.
- **Windows:** use [WSL2](https://learn.microsoft.com/windows/wsl/install) (Ubuntu) and
  run everything from the WSL shell – the helper scripts are bash scripts.
  `mvnw.cmd` is provided for running Maven directly from PowerShell / cmd.
- You never need to install Maven yourself; the wrapper downloads it.

---

## Get sample OSM data

```bash
./scripts/fetch-osm.sh --list        # available cities
./scripts/fetch-osm.sh               # download all of them into data/
./scripts/fetch-osm.sh boston-downtown   # or just one
```

| City | Approx. `.osm` size |
|---|---|
| `boston-downtown` | 4 MB |
| `seattle-downtown` | 6 MB |
| `sf-downtown` | 7 MB |
| `lower-manhattan` | 13 MB |

The script queries the public [Overpass API](https://wiki.openstreetmap.org/wiki/Overpass_API)
for every `highway=*` way inside a bounding box and saves it as OSM **XML** in
`data/<city>.osm` (`data/` is git-ignored).

- Public Overpass servers are often busy. The script retries and falls back to
  mirror servers; if a city still fails, simply run the script again – files that
  were already downloaded are skipped (`--force` re-downloads).
- The converter only reads `.osm` XML. Geofabrik `.osm.pbf` / `.osm.bz2` extracts
  are not supported.
- To add a city, add a line to `city_bbox()` in `scripts/fetch-osm.sh`
  (`south,west,north,east`, find one with [bboxfinder.com](http://bboxfinder.com)).
  Keep the area small (a few km²).

---

## Milestone 1 – Build the graph and view it as GeoJSON

No Docker and no AWS needed.

### How the conversion works

```
data/<city>.osm
      │
      ▼  OsmXmlParser (SAX)            – provided
  List<OsmElement>  (Node, Way, Relation)
      │
      ▼  OsmGraphBuilder.build()       – M1 TODO
         1. Index all nodes → Map<id, (lat, lon)>
         2. Keep routable ways (highway=* tags)
         3. Find graph vertices: way endpoints + nodes shared by several ways
         4. Split each way at vertices → NavigationEdge
            (intermediate nodes → edge.shape geometry)
         5. Emit reverse edges for two-way roads;
            honour oneway=yes / oneway=-1 / motorway / roundabout
  NavigationGraph (protobuf, see map_data.proto)
      │
      ├─▶ GraphToGeoJson           → output/<city>.geojson   (M1)
      └─▶ graph.toByteArray()      → s3://<bucket>/maps/<city>/<version>.pb   (M2, M3)
```

### Step 1 – Implement `OsmGraphBuilder.build()`

File: `navigation-core/src/main/java/com/navigation/core/osm/OsmGraphBuilder.java`.
The class Javadoc describes the algorithm step by step; helpers such as
`haversineMeters`, `isRoutable`, `isOneWay` and `toRoadType` are already provided.

```bash
./scripts/run-tests.sh
```

Before your implementation, 6 of the 21 tests in `OsmGraphBuilderTest` fail with
`UnsupportedOperationException: TODO: implement OsmGraphBuilder.build()`.

✅ **Checkpoint:** `Tests run: 21, Failures: 0, Errors: 0` and `BUILD SUCCESS`.

### Step 2 – Convert a real city

```bash
./scripts/fetch-osm.sh lower-manhattan
./scripts/run-tests.sh --all
```

The integration test converts `data/lower-manhattan.osm` (override with
`-Dosm.file=/path/to/file.osm`) and prints graph statistics: node / edge counts,
edge-length distribution, bounding box, the longest edges and a road-type
breakdown. Do the numbers look plausible for a few km² of downtown?

### Step 3 – Export and look at the graph

```bash
./scripts/export-geojson.sh data/boston-downtown.osm
# → output/boston-downtown.geojson
```

Drag the file into [geojson.io](https://geojson.io) (or open it in QGIS):

- **Lines** – road edges, with `name`, `road_type`, `distance_m`, `max_speed_kmh`.
  Two-way roads are drawn once.
- **Points** – junction nodes.

Things to check: roads follow the street geometry (shape points are used),
nothing is drawn between unrelated streets, and clicking a road shows sensible
properties. Large exports (lower Manhattan is ~20 MB) can be slow in the
browser – start with Boston.

`output/navigation-graph.geojson` is a reference export of lower Manhattan from an
earlier OSM download. Your node / edge counts will not match it exactly (OSM data
changes over time and the download area differs slightly), but the picture should
look the same.

---

## Milestone 2 – Run the converter in Docker and upload to S3

The `map-converter` is a one-shot batch task: one container converts one region
and uploads `s3://<bucket>/maps/<region>/<version>.pb`, then exits with code `0` (success)
or `1` (failure).

### Step 1 – Create a bucket and an IAM user

Never use your AWS root account keys. Create a dedicated IAM user that can only
touch your bucket:

```bash
export BUCKET=navigation-maps-<yourname>     # bucket names are globally unique
aws s3api create-bucket --bucket "$BUCKET" --region us-east-1
aws iam create-user --user-name map-converter

cat > /tmp/map-converter-policy.json <<EOF
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": "s3:ListBucket",
      "Resource": "arn:aws:s3:::${BUCKET}" },
    { "Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject"],
      "Resource": "arn:aws:s3:::${BUCKET}/*" }
  ]
}
EOF
aws iam put-user-policy --user-name map-converter \
  --policy-name map-converter-s3 --policy-document file:///tmp/map-converter-policy.json
aws iam create-access-key --user-name map-converter    # note the two keys
```

- `s3:ListBucket` authorises the `HeadBucket` preflight check (there is no
  `s3:HeadBucket` IAM action).
- `s3:PutObject` is needed for uploads, and `s3:GetObject` for reading the OSM
  input in M3.
- For regions other than `us-east-1`, add
  `--create-bucket-configuration LocationConstraint=<region>`.

### Step 2 – Implement `S3Uploader`

File: `map-converter/src/main/java/com/navigation/converter/s3/S3Uploader.java`

- `verifyBucketAccess()` – `HeadBucket` preflight, so bad credentials fail fast
  before the conversion starts.
- `upload()` – a single `PutObject` with content type `application/x-protobuf`.

Wrap AWS SDK errors in `S3UploadException`.

### Step 3 – Configure and run the container

```bash
cp map-converter/.env.example map-converter/.env
# edit map-converter/.env: CONVERTER_S3_BUCKET, AWS_ACCESS_KEY_ID, AWS_SECRET_ACCESS_KEY
#   (CONVERTER_REGION_NAME / OSM_FILE_HOST_PATH default to lower-manhattan)

docker compose -f map-converter/docker-compose.yml build
docker compose -f map-converter/docker-compose.yml run --rm map-converter
echo "exit code: $?"
aws s3 ls "s3://$BUCKET/maps/lower-manhattan/"
```

The `.osm` file is mounted read-only into the container at `/data/input.osm`.
`.env` is git-ignored – keep it that way.

✅ **Checkpoint:** the log ends with `Upload complete. ETag: …` and
`=== Map Conversion Task completed successfully ===`, the exit code is `0`, and
a new `maps/lower-manhattan/<version>.pb` is listed in S3 (one more per run).

| Symptom | Cause |
|---|---|
| `required variable OSM_FILE_HOST_PATH is missing a value` | `map-converter/.env` does not exist or does not set it |
| `UnsupportedOperationException: … OsmGraphBuilder.build()` / `… S3Uploader.upload()` | That TODO is not implemented yet (or the image was not rebuilt) |
| `Cannot access S3 bucket '…': null (Service: S3, Status Code: 403 …` | Wrong keys, or the IAM policy does not allow `s3:ListBucket` on this bucket |
| `Cannot access S3 bucket '…': null (Service: S3, Status Code: 404 …` | The bucket does not exist – check the name in `.env` |
| `Cannot access S3 bucket '…': Unable to load credentials from any of the providers …` | `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` missing from `.env` |

### Step 4 – One image, any platform

Docker images are built for one CPU architecture. On an Apple-silicon Mac,
`docker compose build` produces a `linux/arm64` image; most cloud VMs (and many
EKS node groups) are `linux/amd64`. Running an image built for the wrong
architecture fails with `exec format error`.

This project builds cleanly for both architectures because:

- the base images (`maven:3.9.6-eclipse-temurin-21`, `eclipse-temurin:21-jre-jammy`)
  are published for `linux/amd64` and `linux/arm64`;
- the protobuf compiler is selected per platform by `os-maven-plugin`
  (`protoc-…-linux-x86_64.exe` vs `protoc-…-linux-aarch_64.exe`);
- everything else is plain Java bytecode.

Try it (run from the repo root):

```bash
docker image inspect map-converter:latest --format '{{.Os}}/{{.Architecture}}'

# Build for the *other* architecture (emulated with QEMU – noticeably slower)
docker buildx build --platform linux/amd64 -f map-converter/Dockerfile \
  -t map-converter:amd64 --load .
docker image inspect map-converter:amd64 --format '{{.Os}}/{{.Architecture}}'
docker run --rm --platform linux/amd64 --entrypoint java map-converter:amd64 -version
```

To publish one tag that works everywhere, build both platforms and push them as
a multi-arch manifest to a registry (Docker Hub, ECR, GHCR, …):

```bash
docker buildx build --platform linux/amd64,linux/arm64 -f map-converter/Dockerfile \
  -t <registry>/map-converter:latest --push .
```

### Optional – run on EC2

`scripts/deploy-ec2.sh` builds and runs the same container on an EC2 instance.
Attach an IAM Instance Profile with the policy from Step 1 instead of using static
keys – the AWS SDK picks up temporary credentials from the instance metadata
service.

On a small instance (t3.micro, 1 GB RAM) add swap first, otherwise the Maven
build inside `docker build` can run out of memory:

```bash
sudo dd if=/dev/zero of=/swapfile bs=1M count=2048 && sudo chmod 600 /swapfile \
  && sudo mkswap /swapfile && sudo swapon /swapfile
```

```bash
sudo dnf install -y git        # Amazon Linux 2023
git clone https://github.com/emilywwyx/navigation-service.git
cd navigation-service
./scripts/fetch-osm.sh lower-manhattan     # or: aws s3 cp s3://$BUCKET/raw/lower-manhattan.osm data/

./scripts/deploy-ec2.sh --region lower-manhattan --osm-file data/lower-manhattan.osm \
  --bucket "$BUCKET" --aws-region us-east-1
aws s3 ls "s3://$BUCKET/maps/lower-manhattan/" --region us-east-1
```

The script:

1. installs Docker if missing (`dnf` on Amazon Linux 2023, `get.docker.com`
   elsewhere) and starts the daemon;
2. falls back to `sudo docker` when the current shell is not yet in the
   `docker` group;
3. builds the image with plain `docker build` (AL2023 ships no
   `docker compose` plugin);
4. runs the container with `--network host` so the AWS SDK can reach the
   instance metadata service (IMDSv2) for the Instance Profile credentials.

---

## Milestone 3 – Convert many cities in parallel on Kubernetes (minikube)

Goal: one Kubernetes Job converts every city in a list, one Pod per city, several
at the same time.

```
ConfigMap map-converter-regions        Indexed Job map-converter-cities
  regions.txt:                           Pod index 0 → lower-manhattan ─┐
    lower-manhattan                      Pod index 1 → sf-downtown      ├─ s3://<bucket>/raw/<city>.osm
    sf-downtown                          Pod index 2 → seattle-downtown │        │ convert
    seattle-downtown                     Pod index 3 → boston-downtown ─┘        ▼
    boston-downtown                                                       s3://<bucket>/maps/<city>/<version>.pb
```

Kubernetes gives each Pod of an
[Indexed Job](https://kubernetes.io/docs/concepts/workloads/controllers/job/#completion-mode)
an environment variable `JOB_COMPLETION_INDEX`. The converter maps that index to
a line of `regions.txt` and downloads that city's input from S3, so every Pod
works on a different city – on any node.

### Step 1 – Start minikube and build the image inside it

```bash
minikube start --driver=docker --cpus 2 --memory 4g
kubectl config current-context        # must print "minikube"

minikube image build -t map-converter:latest -f map-converter/Dockerfile .
minikube image ls | grep map-converter
```

- `minikube start` switches kubectl to the `minikube` context. If you also work
  with other clusters, check the context before every `kubectl apply`.
- If minikube complains about memory, give Docker Desktop more memory
  (Settings → Resources) or start with `--memory 3g`.
- `minikube image build` builds with the Docker daemon *inside* the minikube
  node, so the cluster sees the image immediately – no registry needed. The
  manifests use `imagePullPolicy: IfNotPresent`, so Kubernetes uses that image
  instead of trying to pull `map-converter:latest` from Docker Hub.
- **Re-run the same `minikube image build` command after every code change.**
  Avoid `minikube image load` for this: it caches images by tag and silently
  keeps the old image when you load a rebuilt `map-converter:latest`.

### Step 2 – Namespace, configuration and credentials

Edit `map-converter/k8s/configmap.yaml` and set `CONVERTER_S3_BUCKET` to your bucket. Then:

```bash
kubectl apply -f map-converter/k8s/namespace.yaml
kubectl apply -f map-converter/k8s/configmap.yaml

kubectl -n navigation create secret generic aws-credentials \
  --from-literal=AWS_ACCESS_KEY_ID=<access key id> \
  --from-literal=AWS_SECRET_ACCESS_KEY=<secret access key>
```

Credentials live in a Secret, never in a file in the repository. Both are
injected into the container with `envFrom`.

### Step 3 – A single-city Job

`job-single.yaml` runs the same container as M2, as a Kubernetes Job. The input
file is read from a directory on the minikube node:

```bash
minikube cp data/lower-manhattan.osm /data/osm/lower-manhattan.osm
kubectl apply -f map-converter/k8s/job-single.yaml
kubectl -n navigation get pods -w                 # Ctrl-C once the Pod is Completed
kubectl -n navigation logs job/map-converter-lower-manhattan
```

✅ **Checkpoint:** `kubectl -n navigation get job map-converter-lower-manhattan`
shows `Complete` (1/1), and the log ends with `completed successfully`.

Things to explore:

- `kubectl -n navigation describe job map-converter-lower-manhattan`
- Break it on purpose (e.g. a wrong bucket in the ConfigMap, then delete and
  re-apply the Job). Each Pod exits with code 1, and Kubernetes creates new Pods
  until `backoffLimit: 2` is reached: you end up with 3 Pods in `Error`, and the
  Job is `Failed` with reason `BackoffLimitExceeded`. Restore the ConfigMap
  afterwards (`kubectl apply -f map-converter/k8s/configmap.yaml`).

Delete the Job before moving on:

```bash
kubectl -n navigation delete job map-converter-lower-manhattan
```

### Step 4 – Upload the raw OSM files to S3

A `hostPath` directory only exists on one node, so it does not scale to a real
cluster. Put the inputs in S3 instead:

```bash
./scripts/fetch-osm.sh --upload "s3://$BUCKET/raw/"
aws s3 ls "s3://$BUCKET/raw/"
```

### Step 5 – Implement the Indexed Job support in the converter

- `map-converter/.../task/RegionResolver.java` → `resolveFromRegionsFile()`:
  read `CONVERTER_REGIONS_FILE`, skip blank lines and `#` comments, and return
  the line at `JOB_COMPLETION_INDEX`. Fail with a clear message if the index is
  missing or out of range.
- `map-converter/.../osm/OsmInputFetcher.java` → `downloadFromS3()`: split
  `s3://bucket/key`, download the object to a temporary `<region>.osm` file, and
  return its path.

`MapConversionTask` already calls both. With `CONVERTER_REGION_NAME` set and a
local input path (M2, Step 3 above), neither TODO is reached, so everything you
built so far keeps working.

Rebuild the image inside minikube:

```bash
minikube image build -t map-converter:latest -f map-converter/Dockerfile .
```

### Step 6 – Complete and run `job-indexed.yaml`

Fill in the `TODO`s in `map-converter/k8s/job-indexed.yaml`:

- `completionMode: Indexed`
- `completions` – the number of regions in `regions.txt` (4)
- `parallelism` – how many Pods may run at once (try `2` first)
- `backoffLimitPerIndex` – retries per city
- a `configMap` volume for `map-converter-regions`, mounted at `/config`

Read the existing `env` section: `CONVERTER_REGION_NAME` is not set (the region
comes from the index), and `CONVERTER_OSM_INPUT_PATH` is
`s3://$(CONVERTER_S3_BUCKET)/raw/{region}.osm`. Kubernetes expands
`$(CONVERTER_S3_BUCKET)` from the ConfigMap, and the converter replaces
`{region}`.

```bash
kubectl apply -f map-converter/k8s/job-indexed.yaml
kubectl -n navigation get pods -l job-name=map-converter-cities -w
kubectl -n navigation logs -l job-name=map-converter-cities --prefix --tail=-1 | grep -E "region  |Upload complete"
aws s3 ls "s3://$BUCKET/maps/" --recursive
```

With `parallelism: 2` you will see two Pods running while the other two are
not created yet; each Pod's name contains its index.

✅ **Checkpoint:** `kubectl -n navigation get job map-converter-cities` shows
`Complete` (4/4), and S3 contains a new `maps/<city>/<version>.pb` for all four cities.

Experiments:

- Delete the Job, set `parallelism: 4`, and run it again. How does the total
  time change? (A finished Job does not run again, so it has to be re-created.)
- Add a region without input (e.g. `atlantis`) to `regions.txt`, re-apply the
  ConfigMap, set `completions: 5`, and re-create the Job. Only that index fails
  (`The specified key does not exist`), and the other four cities still complete,
  because each index has its own `backoffLimitPerIndex`. The Job as a whole ends
  as `Failed` with `4/5` completions;
  `kubectl -n navigation get job map-converter-cities -o jsonpath='{.status.failedIndexes}'`
  shows which index failed.
- Set `completions` larger than the number of regions – what error does
  `RegionResolver` report?

### Run it again / add a city

A finished Job never runs again, so re-converting means re-creating it. Each run
adds a new version per city; nothing is overwritten.

```bash
kubectl -n navigation delete job map-converter-cities --ignore-not-found
kubectl apply -f map-converter/k8s/job-indexed.yaml
```

To add a city:

1. add its bounding box to `city_bbox()` in `scripts/fetch-osm.sh` and run
   `./scripts/fetch-osm.sh --upload "s3://$BUCKET/raw/"` (cities already in `data/` are not downloaded again);
2. add the name to `regions.txt` in `configmap.yaml` and re-apply the ConfigMap;
3. set `completions` in `job-indexed.yaml` to the new number of regions – it is
   not derived from `regions.txt` automatically;
4. re-create the Job as above.

If you changed converter code, re-run `minikube image build …` first.

### Clean up

```bash
kubectl delete namespace navigation
minikube stop            # or: minikube delete
```

---

## Bonus – Run the Indexed Job on Amazon EKS

Do this one on your own – you have all the pieces. An outline:

1. **Cluster** – `eksctl create cluster --name navigation --region us-east-1 --nodes 2`
   (check the node instance type: `t3.*` is amd64, `t4g.*` is arm64).
2. **Registry** – create an ECR repository, log in with
   `aws ecr get-login-password | docker login …`, and push a **multi-arch** image
   with `docker buildx build --platform linux/amd64,linux/arm64 … --push` (M2, Step 4).
   Point the Job's `image:` at the ECR URI.
3. **Credentials without keys (IRSA)** – instead of the `aws-credentials` Secret,
   create an IAM role for a Kubernetes service account
   (`eksctl utils associate-iam-oidc-provider`, then
   `eksctl create iamserviceaccount --namespace navigation --name map-converter …`
   with the policy from M2, Step 1). Set `serviceAccountName: map-converter` in the Pod
   spec and remove the `secretRef`. The AWS SDK in the converter picks up the
   web-identity token automatically.
4. Apply the namespace, ConfigMap and your Indexed Job, and verify the same
   checkpoint as in M3.
5. **Delete the cluster when you are done** – `eksctl delete cluster --name navigation`.
   EKS control planes and nodes are billed by the hour.

---

## Milestone 4 (preview) – navigation-service

A Spring Boot REST API that loads `NavigationGraph`s and answers shortest-path
queries. The upcoming exercises:

- `routing/DijkstraRouter.java` and `routing/AStarRouter.java` – relax outgoing
  edges and reconstruct the path.
- `storage/lmdb/LmdbGraphStore.java` – persist graphs in LMDB instead of memory.

Graphs are persisted in **LMDB** (`LmdbGraphStore`, the `@Primary` `GraphStore`),
keyed by region name, so they survive restarts. Reads parse the protobuf
straight from the memory-mapped value (zero copy). Settings live under
`navigation.lmdb.*` (`path`, `map-size-bytes`).

> lmdbjava reads `java.nio.Buffer.address` reflectively, which Java 17+ blocks.
> The pom therefore passes
> `--add-opens java.base/java.nio=ALL-UNNAMED --add-opens java.base/sun.nio.ch=ALL-UNNAMED`
> to Surefire and `spring-boot:run`, and writes the same `Add-Opens` into the
> jar manifest, so `java -jar` works without extra flags.

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/graphs/ingest?filePath=…&regionName=…` | Parse an OSM file, build and store the graph |
| `GET` | `/api/v1/graphs` | List stored regions |
| `GET` | `/api/v1/graphs/{regionName}` | Graph summary |
| `DELETE` | `/api/v1/graphs/{regionName}` | Delete a stored graph |
| `POST` | `/api/v1/routes` | Compute a shortest-path route |

```bash
./mvnw spring-boot:run -pl navigation-service
```

---

## Exercise checklist

| Milestone | File | What to implement |
|---|---|---|
| M1 | `navigation-core/.../osm/OsmGraphBuilder.java` | `build()` – vertices, way splitting, directed edges, bounding box |
| M2 | `map-converter/.../s3/S3Uploader.java` | `verifyBucketAccess()` (HeadBucket), `upload()` (PutObject) |
| M3 | `map-converter/.../task/RegionResolver.java` | `resolveFromRegionsFile()` |
| M3 | `map-converter/.../osm/OsmInputFetcher.java` | `downloadFromS3()` |
| M3 | `map-converter/k8s/job-indexed.yaml` | Indexed Job fields + regions ConfigMap volume |
| Bonus | – | EKS cluster, ECR image, IRSA |
| M4 | `navigation-service/.../routing/*Router.java`, `storage/lmdb/LmdbGraphStore.java` | Routing algorithms, LMDB storage |

## Progress

| Milestone | File | Status |
|---|---|---|
| M1 | `navigation-core/.../OsmGraphBuilder.java` – `build()` | ✅ junction detection, way splitting, one-way handling, edge generation |
| M2 | `map-converter/.../S3Uploader.java` – `upload()` / `verifyBucketAccess()` | ✅ `PutObject` to a versioned key; `HeadBucket` preflight |
| M2 | `map-converter/.../ConverterConfig.java` – `s3OutputKey()` | ✅ `maps/{region}/{yyyyMMdd'T'HHmmss'Z'}.pb`, every run kept as a version |
| M2 | `scripts/deploy-ec2.sh` | ✅ works on Amazon Linux 2023 (Instance Profile, no static keys) |
| M3 | `map-converter/.../RegionResolver.java`, `OsmInputFetcher.java`, `k8s/job-indexed.yaml` | ⏳ |
| Bonus | EKS | ⏳ |
| M4 | `navigation-service/.../LmdbGraphStore.java` | ✅ LMDB persistence, with `LmdbGraphStoreTest` |
| M4 | `navigation-service/.../DijkstraRouter.java`, `AStarRouter.java` | ⏳ edge relaxation + path reconstruction |
