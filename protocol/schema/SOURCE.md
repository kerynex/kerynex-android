This directory contains the API definitions, shared types, Buf configuration and dependency lock from [kerynex-proto v0.3.0](https://github.com/kerynex/kerynex-proto/tree/v0.3.0/proto), licensed under MPL 2.0.

When upgrading, refresh `api/`, `shared/`, `buf.yaml`, `buf.lock` and the upstream license together. Update the checkout in the [verification workflow](../../.github/workflows/verify.yml) to match. Local builds use this snapshot and do not require a sibling checkout.
