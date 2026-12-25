"""The demo's filling module (demo/), authored with aas-model.

The module is aas-model's ``dispensingModule`` resource: an IMA dispensing module with an OPC UA interface. This
script writes two files from it, both generated, never edited by hand:

- ``demo/module/DispensingModuleAAS.json``: the Resource the module publishes when it registers, as the module
  simulators of the AP2030 lab export it (``model_dump_json``), with its OPC UA base set to the demo's module;
- ``demo/aas/filling-module.json``: the AAS environment that registration builds from it
  (``build_from_model``, serialized as BaSyx JSON), which BaSyx loads at startup in place of a registration
  service.

Regenerate from fixtures/ after changing aas-model:

    uv run python -m demo
"""

from __future__ import annotations

import json
from pathlib import Path

from aas_model import Resource, build_from_model
from basyx.aas.adapter.json import json_serialization

from catalog import RESOURCES

DEMO = Path(__file__).resolve().parent.parent / "demo"
#: Where the module's OPC UA server is reachable on the demo's network.
OPCUA_BASE = "opc.tcp://filling-module:4840/dispensing/"


def resource() -> Resource:
    module = RESOURCES["dispensingModule"]()
    export = json.loads(module.model_dump_json())
    for description in export["asset_interfaces_description"]["InterfaceTemplateForOPCUA"].values():
        description["EndpointMetadata"]["base"]["value"] = OPCUA_BASE
    return Resource.model_validate(export)


def main() -> None:
    module = resource()
    (DEMO / "module").mkdir(parents=True, exist_ok=True)
    (DEMO / "aas").mkdir(parents=True, exist_ok=True)
    (DEMO / "module" / f"{module.id_short}.json").write_text(module.model_dump_json(indent=2) + "\n", encoding="utf-8")
    environment = json.loads(json_serialization.object_store_to_json(build_from_model(module)))
    (DEMO / "aas" / "filling-module.json").write_text(json.dumps(environment, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {module.id_short}: {len(environment.get('submodels', []))} submodels")


if __name__ == "__main__":
    main()
