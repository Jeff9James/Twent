#!/usr/bin/env node
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const agentDir = path.join(__dirname, 'app/src/main/java/com/twent/features/agent');
const files = [
  'ActionExecutor.kt',
  'AgentTools.kt',
  'ElementResolver.kt',
  'StableIdMapper.kt',
  'WorkflowTier.kt',
  'SlowPathExecutor.kt',
  'ScreenObserver.kt',
];

let hasErrors = false;

for (const file of files) {
  const fullPath = path.join(agentDir, file);
  if (!fs.existsSync(fullPath)) {
    console.error(`MISSING: ${fullPath}`);
    hasErrors = true;
    continue;
  }
  const content = fs.readFileSync(fullPath, 'utf8');
  const lines = content.split('\n');

  if (file === 'ActionExecutor.kt') {
    if (!content.includes('import android.util.Log')) {
      console.error(`ActionExecutor.kt: missing Log import`);
      hasErrors = true;
    }
    if (content.includes('JsonElement.primitive')) {
      console.error(`ActionExecutor.kt: still has JsonElement property`);
      hasErrors = true;
    }
    if (content.includes('private val JsonElement.primitive')) {
      console.error(`ActionExecutor.kt: still has private JsonElement property`);
      hasErrors = true;
    }
    if (!content.includes('asPrimitive')) {
      console.error(`ActionExecutor.kt: missing asPrimitive helper`);
      hasErrors = true;
    }
  }

  if (file === 'StableIdMapper.kt') {
    if (content.includes('val lastKnownBounds: StableBounds')) {
      console.error(`StableIdMapper.kt: lastKnownBounds is still val`);
      hasErrors = true;
    }
    if (content.includes('companion object {')) {
      console.error(`StableIdMapper.kt: still has companion object`);
      hasErrors = true;
    }
    if (!content.includes('MAX_REGISTRY_SIZE')) {
      console.error(`StableIdMapper.kt: missing MAX_REGISTRY_SIZE`);
      hasErrors = true;
    }
  }

  console.log(`OK: ${file}`);
}

if (hasErrors) {
  process.exit(1);
} else {
  console.log('\nAll checks passed');
  process.exit(0);
}
