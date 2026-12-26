import { startService } from "./local.mjs";

// The whole service on this computer, until it's stopped: for the apps' own checks of "Ascolta insieme"
// (TogetherTest on Windows). Prints its address.

const service = await startService({}, { secure: false });
console.log(await service.address());
