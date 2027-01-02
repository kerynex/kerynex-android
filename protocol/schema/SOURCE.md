This directory contains the API definitions, shared types, Buf configuration and dependency lock from [kerynex-proto 201570e](https://github.com/kerynex/kerynex-proto/tree/201570eee00beaf8a92531390ea855d9d19b22c8/proto), licensed under MPL 2.0.

When upgrading, refresh `api/`, `shared/`, `buf.yaml`, `buf.lock` and the upstream license together. Update the checkout in the [verification workflow](../../.github/workflows/verify.yml) to match. Local builds use this snapshot and do not require a sibling checkout.
