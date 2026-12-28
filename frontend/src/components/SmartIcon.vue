<script setup lang="ts">
import { computed, shallowRef, watch } from 'vue'
import { Icon } from '@iconify/vue'
import {
  Activity, Binary, Blocks, BookMarked, Box, BrainCircuit, Braces, Bug,
  Cable, Cloud, Code2, Cpu, Database, FileCode2, FolderCode, GitBranch,
  HardDrive, Layers3, Lightbulb, Network, Package, PanelsTopLeft,
  RadioTower, Server, ShieldCheck, Split, Terminal, Workflow,
} from '@lucide/vue'
const linuxIcon = () => import('@iconify-icons/devicon/linux')
const ubuntuIcon = () => import('@iconify-icons/devicon/ubuntu')
const javaIcon = () => import('@iconify-icons/devicon/java')
const springIcon = () => import('@iconify-icons/devicon/spring')
const dockerIcon = () => import('@iconify-icons/devicon/docker')
const kubernetesIcon = () => import('@iconify-icons/devicon/kubernetes')
const mysqlIcon = () => import('@iconify-icons/devicon/mysql')
const redisIcon = () => import('@iconify-icons/devicon/redis')
const postgresqlIcon = () => import('@iconify-icons/devicon/postgresql')
const mongodbIcon = () => import('@iconify-icons/devicon/mongodb')
const nginxIcon = () => import('@iconify-icons/devicon/nginx')
const vueIcon = () => import('@iconify-icons/devicon/vuejs')
const nodeIcon = () => import('@iconify-icons/devicon/nodejs')
const typescriptIcon = () => import('@iconify-icons/devicon/typescript')
const javascriptIcon = () => import('@iconify-icons/devicon/javascript')
const gitIcon = () => import('@iconify-icons/devicon/git')
const githubIcon = () => import('@iconify-icons/devicon/github')
const goIcon = () => import('@iconify-icons/devicon/go')
const pythonIcon = () => import('@iconify-icons/devicon/python')
const reactIcon = () => import('@iconify-icons/devicon/react')
const rabbitmqIcon = () => import('@iconify-icons/devicon/rabbitmq')
const kafkaIcon = () => import('@iconify-icons/devicon/apachekafka')
const elasticsearchIcon = () => import('@iconify-icons/devicon/elasticsearch')
const mavenIcon = () => import('@iconify-icons/devicon/maven')
const gradleIcon = () => import('@iconify-icons/devicon/gradle')
const tomcatIcon = () => import('@iconify-icons/devicon/tomcat')
const jenkinsIcon = () => import('@iconify-icons/devicon/jenkins')
const hadoopIcon = () => import('@iconify-icons/devicon/hadoop')
const prometheusIcon = () => import('@iconify-icons/devicon/prometheus')
const grafanaIcon = () => import('@iconify-icons/devicon/grafana')
const bashIcon = () => import('@iconify-icons/devicon/bash')

const props = withDefaults(defineProps<{
  text: string
  secondaryText?: string
  size?: number
  neutralFallback?: boolean
  imageUrl?: string | null
}>(), {
  secondaryText: '',
  size: 22,
  neutralFallback: false,
  imageUrl: null,
})

const imageFailed = shallowRef(false)
watch(() => props.imageUrl, () => {
  imageFailed.value = false
})
const showCustomImage = computed(() => Boolean(props.imageUrl && !imageFailed.value))

// 优先匹配真实技术 Logo；按需加载本地模块，不依赖第三方图标服务。
const technologyRules = [
  { pattern: /typescript|type\s*script|\bts\b/i, icon: typescriptIcon },
  { pattern: /javascript|java\s*script|\bjs\b|ecmascript/i, icon: javascriptIcon },
  { pattern: /spring\s*boot|spring\s*cloud|springcloud|spring/i, icon: springIcon },
  { pattern: /kubernetes|\bk8s\b/i, icon: kubernetesIcon },
  { pattern: /postgres(?:ql)?|pgsql/i, icon: postgresqlIcon },
  { pattern: /mysql/i, icon: mysqlIcon },
  { pattern: /redis/i, icon: redisIcon },
  { pattern: /mongodb|mongo\b/i, icon: mongodbIcon },
  { pattern: /rabbit\s*mq/i, icon: rabbitmqIcon },
  { pattern: /kafka/i, icon: kafkaIcon },
  { pattern: /elastic\s*search|elasticsearch/i, icon: elasticsearchIcon },
  { pattern: /node\.?js|nodejs/i, icon: nodeIcon },
  { pattern: /vue(?:\.?js)?|vue3/i, icon: vueIcon },
  { pattern: /\breact(?:\.?js)?\b/i, icon: reactIcon },
  { pattern: /ubuntu/i, icon: ubuntuIcon },
  { pattern: /linux|\bgnu\b/i, icon: linuxIcon },
  { pattern: /java(?!script)/i, icon: javaIcon },
  { pattern: /docker/i, icon: dockerIcon },
  { pattern: /nginx/i, icon: nginxIcon },
  { pattern: /python/i, icon: pythonIcon },
  { pattern: /golang|go\s*语言|\bgo\b/i, icon: goIcon },
  { pattern: /github/i, icon: githubIcon },
  { pattern: /\bgit(?!hub|lab)\b/i, icon: gitIcon },
  { pattern: /jenkins/i, icon: jenkinsIcon },
  { pattern: /maven/i, icon: mavenIcon },
  { pattern: /gradle/i, icon: gradleIcon },
  { pattern: /prometheus/i, icon: prometheusIcon },
  { pattern: /grafana/i, icon: grafanaIcon },
  { pattern: /hadoop/i, icon: hadoopIcon },
  { pattern: /tomcat/i, icon: tomcatIcon },
  { pattern: /\bbash\b/i, icon: bashIcon },
]

// 无品牌 Logo 时，根据知识领域选择线条图标。
const semanticRules = [
  { pattern: /dubbo|微服务|rpc|grpc|服务治理|注册中心|nacos|zookeeper/i, icon: Network },
  { pattern: /消息队列|消息中间件|生产者|消费者|\bmq\b/i, icon: RadioTower },
  { pattern: /缓存|数据库|索引|事务|\bsql\b|持久化|存储/i, icon: Database },
  { pattern: /load\s*balancer|load\s*balancing|负载均衡/i, icon: Split },
  { pattern: /网络|\btcp\b|\budp\b|https?|\bdns\b|socket|网关/i, icon: Cable },
  { pattern: /容器|编排|部署|devops|运维|ci\/cd/i, icon: Blocks },
  { pattern: /安全|认证|鉴权|授权|权限|加密|\bjwt\b|oauth/i, icon: ShieldCheck },
  { pattern: /算法|数据结构|排序|二叉树|图论|哈希/i, icon: Binary },
  { pattern: /进程|线程|内核|并发|死锁|\bcpu\b/i, icon: Cpu },
  { pattern: /测试|单测|集成测试|性能测试|缺陷/i, icon: Bug },
  { pattern: /前端|\bcss\b|\bhtml\b|浏览器|页面|组件/i, icon: PanelsTopLeft },
  { pattern: /接口|\bapi\b|\brest\b|graphql/i, icon: Code2 },
  { pattern: /日志|监控|指标|链路追踪/i, icon: Activity },
  { pattern: /文件|脚本|shell|命令行|终端/i, icon: Terminal },
  { pattern: /设计模式|架构|\bddd\b|分布式/i, icon: Workflow },
]

const fallbackIcons = [
  BookMarked, Box, BrainCircuit, Braces, Cloud, Code2, Database,
  FileCode2, FolderCode, GitBranch, HardDrive, Layers3, Lightbulb,
  Network, Package, Server, Terminal, Workflow,
]
const palettes = [
  { background: '#edf4ff', color: '#3b68cd' },
  { background: '#f0edff', color: '#7755d7' },
  { background: '#e8f7f3', color: '#208c79' },
  { background: '#fff3e7', color: '#ba6b24' },
  { background: '#fcecf3', color: '#b35085' },
  { background: '#e9f5fa', color: '#277d9d' },
]

// 同一文本始终得到同一个哈希，不会因刷新或列表顺序而跳动。
function stableHash(value: string): number {
  let hash = 2166136261
  for (const character of value.normalize('NFKC').toLowerCase()) {
    hash ^= character.codePointAt(0) ?? 0
    hash = Math.imul(hash, 16777619)
  }
  return hash >>> 0
}

function findTechnology(value: string) {
  return technologyRules.find((rule) => rule.pattern.test(value))?.icon ?? null
}

function findSemantic(value: string) {
  return semanticRules.find((rule) => rule.pattern.test(value))?.icon ?? null
}

const hash = computed(() => stableHash(props.text))
const neutralPalette = { background: '#eef2f6', color: '#64748b' }
const resolved = computed(() => {
  const logo = findTechnology(props.text)
  if (logo) return { logo, symbol: null, matched: true }
  const semantic = findSemantic(props.text)
  if (semantic) return { logo: null, symbol: semantic, matched: true }
  const secondaryLogo = findTechnology(props.secondaryText)
  if (secondaryLogo) return { logo: secondaryLogo, symbol: null, matched: true }
  const secondarySemantic = findSemantic(props.secondaryText)
  if (secondarySemantic) return { logo: null, symbol: secondarySemantic, matched: true }
  return {
    logo: null,
    symbol: props.neutralFallback ? Layers3 : fallbackIcons[hash.value % fallbackIcons.length]!,
    matched: false,
  }
})
const palette = computed(() => (props.neutralFallback && !resolved.value.matched ? neutralPalette : palettes[hash.value % palettes.length]!))

// 仅加载当前命中的品牌图标，避免首页打包所有 SVG 数据。
const logoData = shallowRef<Awaited<ReturnType<typeof linuxIcon>>['default'] | null>(null)
const fallbackSymbol = computed(() => (props.neutralFallback ? Layers3 : fallbackIcons[hash.value % fallbackIcons.length]!))

watch(() => resolved.value.logo, async (load, _previous, onCleanup) => {
  let active = true
  onCleanup(() => { active = false })
  logoData.value = null
  if (!load) return
  try {
    const module = await load()
    if (active) logoData.value = module.default
  } catch {
    // 本地资源暂不可用时保留线条图标，避免出现空白或未处理的异常。
  }
}, { immediate: true })
</script>

<template>
  <span
    class="smart-icon"
    :class="{ 'has-custom-image': showCustomImage }"
    :style="showCustomImage ? undefined : { backgroundColor: palette.background, color: palette.color }"
    aria-hidden="true"
  >
    <img
      v-if="showCustomImage"
      :src="imageUrl!"
      :width="size"
      :height="size"
      alt=""
      class="custom-icon-img"
      @error="imageFailed = true"
    />
    <Icon v-else-if="logoData" :icon="logoData" :width="size" :height="size" />
    <component :is="resolved.symbol ?? fallbackSymbol" v-else :size="size" :stroke-width="1.9" />
  </span>
</template>

<style scoped>
.smart-icon { display: grid; place-items: center; flex-shrink: 0; }
.smart-icon.has-custom-image { background: transparent; }
.custom-icon-img { display: block; object-fit: contain; border-radius: 6px; }
.smart-icon :deep(svg) { display: block; }
</style>
