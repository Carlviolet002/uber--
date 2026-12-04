// 商家列表通用逻辑：真实店铺数据 + userMock 营销标签，供首页/频道页/收藏页/搜索页复用
import { ref } from 'vue'
import api from '../api'
import { getMarketingTags } from '../mock/userMock'
import { useLocationStore } from '../stores/location'

// 频道二级分类 → 店名关键词。后端只有一级 categoryName，二级分类用店名关键词兜底，
// 避免点开「火锅」「奶茶咖啡」等分类条出现空列表。null 表示无名称特征，放行该频道全部店铺。
const SUB_CAT_KEYWORDS = {
  '家常菜': ['黄焖鸡', '盖浇饭', '米饭'],
  '火锅': ['火锅', '香锅'],
  '川湘菜': ['香锅', '麻辣'],
  '小吃快餐': ['小吃', '汉堡', '炸鸡', '快餐'],
  '小吃西餐': ['小吃', '汉堡', '炸鸡', '披萨'],
  '汉堡披萨': ['汉堡', '披萨'],
  '炸鸡炸串': ['炸鸡', '炸串', '鸡排'],
  '奶茶咖啡': ['奶茶', '鲜果茶', '冰城', '咖啡'],
  '蛋糕甜点': ['蛋糕', '烘焙', '甜点'],
  '冰淇淋': ['冰淇淋', 'DQ'],
  '水果捞': ['水果捞'],
  '零食饮料': ['零食', '饮料', '便利店'],
  '粮油调味': ['粮油', '调味', '超市'],
  '日用百货': ['日用', '百货', '便利店'],
  '酒水乳品': ['酒水', '乳品', '超市', '便利店'],
  '约30分钟': null,
  '多人餐': null
}

export function useShopList() {
  const shops = ref([])
  const marketing = ref({})
  const loading = ref(true)
  const locationStore = useLocationStore()

  const loadShops = async () => {
    loading.value = true
    try {
      // 已定位则把经纬度传给后端，由后端回算距离并按距离排序
      const params = locationStore.hasCoords()
        ? { lng: locationStore.lng, lat: locationStore.lat }
        : {}
      shops.value = (await api.shopList(params)) || []
    } catch (e) {
      // 拦截器已提示
    } finally {
      loading.value = false
    }
    loadMarketing()
  }

  // 营销标签并行加载（mock 延时 300-500ms/店，Promise.all 并发）
  const loadMarketing = async () => {
    const list = shops.value
    const results = await Promise.all(list.map(async (s) => [s.id, await getMarketingTags(s.id)]))
    const map = {}
    results.forEach(([id, data]) => {
      map[id] = data
    })
    marketing.value = map
  }

  // 分类过滤（弃用前端 hash 假分组，改按后端真实 categoryName）：
  //  - channel（可选）：频道名即店铺品类（金刚区一级分类），先精准过滤；
  //    「更多」入口跳搜索页，频道页不会出现，这里做防御放行。
  //  - activeCat：频道内/首页横向分类条（二级），优先按 categoryName 匹配，
  //    再兼容店名关键词（如「火锅」命中「蜀香麻辣香锅」）。
  const filterByCat = (list, activeCat, channel) => {
    let result = list
    if (channel && channel !== '更多') {
      result = result.filter((s) => s.categoryName === channel)
    }
    if (!activeCat || activeCat === '全部') return result
    const kws = SUB_CAT_KEYWORDS[activeCat]
    if (kws === null) return result
    return result.filter((s) => {
      if (s.categoryName === activeCat) return true
      const name = s.name || ''
      return kws ? kws.some((k) => name.includes(k)) : name.includes(activeCat)
    })
  }

  return { shops, marketing, loading, loadShops, filterByCat }
}
