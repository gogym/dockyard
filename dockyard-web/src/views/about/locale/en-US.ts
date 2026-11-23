export default {
  'about.hero.tagline':
    'Services as ships, deployment as dock — release, restart and roll back, all under calm control',
  'about.intro.title': 'Introduction',
  'about.intro.body':
    'DockYard is a deployment management platform for containerized delivery: with a built-in CI/CD step-orchestration engine, it chains code checkout, source build, image build & push, container deployment and health checks into visual, approvable and reversible release pipelines. From service definition, server and credential management, to multi-environment release, real-time logs and DORA metrics, it covers the full software delivery loop.',
  'about.value.title': 'Value System',
  'about.value.subtitle':
    'Simple, convenient, controllable, measurable — turning release from an engineering burden into a daily action',
  'about.value.stat.script': 'Groovy scripts',
  'about.value.stat.plugin': 'Plugins to install',
  'about.value.stat.step': 'Steps to release',
  'about.value.stat.dora': 'DORA metrics',
  'about.value.pillar.simple.title': 'Simple',
  'about.value.pillar.simple.slogan': 'Zero scripts, zero barrier, WYSIWYG',
  'about.value.pillar.simple.b1':
    'Visual step orchestration with built-in build & deploy templates — no Jenkinsfile to write',
  'about.value.pillar.simple.b2':
    'Form-based configuration and a bilingual UI: new members ship on day one',
  'about.value.pillar.simple.b3':
    'Orchestration groups for batch releases; complex flows become reusable templates',
  'about.value.pillar.convenient.title': 'Convenient',
  'about.value.pillar.convenient.slogan': 'Out of the box, one platform closes the loop',
  'about.value.pillar.convenient.b1':
    'Checkout, build, push, deploy and health check run through one built-in engine pipeline',
  'about.value.pillar.convenient.b2':
    'Servers, credentials, environments and toolchains managed in one place — no plugin assembly',
  'about.value.pillar.convenient.b3':
    'Webhook & cron triggers plus one-click rollback keep delivery flowing',
  'about.value.pillar.control.title': 'Controllable',
  'about.value.pillar.control.slogan': 'Gates first, trails after — every release with confidence',
  'about.value.pillar.control.b1':
    'Risky releases require approval before execution, with batch approve/reject',
  'about.value.pillar.control.b2':
    'Full operation audit trail and a version timeline to trace back anytime',
  'about.value.pillar.control.b3':
    'Encrypted credential storage with scoped references — no plaintext at rest',
  'about.value.pillar.measure.title': 'Measurable',
  'about.value.pillar.measure.slogan': 'Let data speak, improve delivery continuously',
  'about.value.pillar.measure.b1':
    'Built-in DORA quartet: frequency, lead time, success rate and time to restore',
  'about.value.pillar.measure.b2':
    'Live logs and resource monitoring pinpoint delivery bottlenecks',
  'about.value.pillar.measure.b3':
    'Release reports and trend charts back retrospective decisions',
  'about.compare.title': 'DockYard vs Jenkins',
  'about.compare.subtitle':
    'Same container-delivery goal, two paths: scripts & plugin assembly vs a built-in closed loop',
  'about.compare.col.dim': 'Dimension',
  'about.compare.col.jenkins': 'Jenkins',
  'about.compare.col.dockyard': 'DockYard',
  'about.compare.col.badge': 'This platform',
  'about.compare.path.j1': 'Write Jenkinsfile',
  'about.compare.path.j2': 'Pick & install plugins',
  'about.compare.path.j3': 'Debug Groovy scripts',
  'about.compare.path.j4': 'Maintain plugin upgrades',
  'about.compare.path.d1': 'Define service',
  'about.compare.path.d2': 'Orchestrate steps',
  'about.compare.path.d3': 'Approve & release',
  'about.compare.row.threshold.dim': 'Learning curve',
  'about.compare.row.threshold.jenkins':
    'Groovy and Jenkinsfile syntax come first; writing and debugging pipelines is costly',
  'about.compare.row.threshold.dockyard':
    'Visual step orchestration plus form-based config: zero scripts, shipping on day one',
  'about.compare.row.plugins.dim': 'Capability assembly',
  'about.compare.row.plugins.jenkins':
    'Thousands of plugins to choose and install; compatibility and upgrades are on you',
  'about.compare.row.plugins.dockyard':
    'Delivery capabilities built in as a closed loop: zero plugins, zero upgrade burden',
  'about.compare.row.pipeline.dim': 'Pipeline definition',
  'about.compare.row.pipeline.jenkins':
    'Pipeline as Code is flexible but hard to read and maintain',
  'about.compare.row.pipeline.dockyard':
    'Step templates and orchestration groups, WYSIWYG with reproducible snapshot runs',
  'about.compare.row.approval.dim': 'Release approval',
  'about.compare.row.approval.jenkins':
    'Approval flows depend on third-party plugins or external systems',
  'about.compare.row.approval.dockyard':
    'Built-in approval gates: risky releases approved first, batch approval supported',
  'about.compare.row.observe.dim': 'Log observability',
  'about.compare.row.observe.jenkins':
    'Console logs only; container logs and resource monitoring must be self-built',
  'about.compare.row.observe.dockyard':
    'SSE live task logs, container log following and resource monitoring in one place',
  'about.compare.row.rollback.dim': 'Rollback & recovery',
  'about.compare.row.rollback.jenkins':
    'Rollback scripts hand-written; resume-from-failure implemented yourself',
  'about.compare.row.rollback.dockyard':
    'One-click rollback from the version timeline; automatic resume from failed steps',
  'about.compare.row.env.dim': 'Multi-environment',
  'about.compare.row.env.jenkins':
    'Folders and parameters by convention, prone to environment drift',
  'about.compare.row.env.dockyard':
    'Managed environments, standardized variable injection, one-click promotion',
  'about.compare.row.credential.dim': 'Credential security',
  'about.compare.row.credential.jenkins':
    'Credentials plugin storage; usage authorization relies on extra conventions',
  'about.compare.row.credential.dockyard':
    'Encrypted vault with service-scoped references — no plaintext at rest',
  'about.compare.row.metrics.dim': 'Delivery metrics',
  'about.compare.row.metrics.jenkins':
    'Efficiency stats depend on external plugins or self-built reports',
  'about.compare.row.metrics.dockyard':
    'Built-in DORA reports make delivery improvements evidence-based',
  'about.compare.row.ux.dim': 'Interface experience',
  'about.compare.row.ux.jenkins':
    'Classic UI shows its age; Chinese and dark mode need extra plugins',
  'about.compare.row.ux.dockyard':
    'Modern bilingual UI with dark mode, command palette and shortcuts',
  'about.compare.note':
    'The comparison reflects typical self-hosted Jenkins practice (scripted pipelines + plugin assembly). DockYard does not aim to cover general-purpose CI: complex compile-and-test matrices remain Jenkins’ specialty. DockYard focuses on the last mile of container delivery, making the most frequent release actions simple, convenient, controllable and measurable.',
  'about.features.title': 'Features',
  'about.feature.deploy.title': 'Deploy Orchestration',
  'about.feature.deploy.desc': 'Batch multi-service deploys with step-level pipeline snapshots',
  'about.feature.approval.title': 'Approvals',
  'about.feature.approval.desc': 'Gate risky deploys behind approval, with batch approve/reject',
  'about.feature.status.title': 'Service Status',
  'about.feature.status.desc': 'Container status overview with live runtime log following',
  'about.feature.server.title': 'Server Management',
  'about.feature.server.desc': 'Unified local & remote servers, env checks and disk cleanup',
  'about.feature.credential.title': 'Credential Vault',
  'about.feature.credential.desc': 'Encrypted SSH credential storage with scoped references',
  'about.feature.trigger.title': 'Triggers',
  'about.feature.trigger.desc': 'Webhook and cron triggers for hands-free delivery',
  'about.feature.report.title': 'DORA Reports',
  'about.feature.report.desc': 'Frequency, lead time, success rate and time to restore',
  'about.feature.audit.title': 'Audit Log',
  'about.feature.audit.desc': 'Full operation trail with traceable accountability',
  'about.arch.title': 'Architecture',
  'about.arch.desc':
    'The platform ships its own step-orchestration engine, running a single pipeline from code checkout to container go-live — visual, approvable and reversible all the way.',
  'about.arch.frontend.label': 'Frontend',
  'about.arch.frontend.items': 'Vue 3 · TypeScript · Arco Design Vue · Pinia · vue-i18n · ECharts',
  'about.arch.backend.label': 'Application',
  'about.arch.backend.items': 'Spring Boot · MyBatis-Plus · JWT auth · Snowflake ID · SSE push',
  'about.arch.engine.label': 'Execution',
  'about.arch.engine.items':
    'Step-orchestration engine · Git · JDK / Maven toolchains · Docker / Docker Compose · SSH (JSch) · concurrent multi-server orchestration',
  'about.stack.title': 'Tech Stack',
  'about.meta.title': 'Runtime Info',
  'about.meta.version': 'Version',
  'about.meta.license': 'License',
  'about.meta.licenseValue': 'Free for personal use · Commercial license required',
  'about.meta.licenseNote':
    'This software is free for personal and non-commercial use; commercial use (including internal production deployments) requires prior written permission from the author. See the LICENSE file for details.',
  'about.meta.author': 'Author',
};