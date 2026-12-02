window.__ModuleLoader__.load({
  id: '@dsh-android/deck-environment',
  factory(require) {
    const React = require('react')
    const {Button, Switch} = require('@deepseek-ai/dsh-client-ui-primitives')
    const h = React.createElement
    const text = (zh,en) => (document.documentElement.lang || navigator.language).startsWith('zh') ? zh : en
    const title = () => text('运行环境','Runtime environment')

    function Row({label,description,children}) {
      return h('div',{className:'dsh-gs-row'},
        h('div',{className:'dsh-gs-text'},h('div',{className:'dsh-gs-title'},label),
          description && h('div',{className:'dsh-gs-desc'},description)),
        children)
    }
    function EnvironmentSettings() {
      const bridge=window.androidBridge
      function read(){try{return JSON.parse(bridge.runtimeEnvironment())}catch{return {}}}
      const [state,setState]=React.useState(read)
      React.useEffect(()=>{
        const update=()=>setState(read())
        window.addEventListener('focus',update)
        window.addEventListener('deck-settings-changed',update)
        return ()=>{window.removeEventListener('focus',update);window.removeEventListener('deck-settings-changed',update)}
      },[])
      if (!state.mode) return h('p',{role:'alert',className:'dsh-gs-alert'},text('未能连接运行环境。','Runtime connection unavailable.'))
      const dd=state.mode==='dd'
      const button=(label,onClick)=>h('div',{className:'dsh-gs-control'},
        h(Button,{size:'sm',variant:'outline',onClick},label))
      const settings=text('系统设置','System settings')
      // android-general is the upstream settings-row style scope. All controls come from ui-primitives.
      return h('div',{'data-plugin':'android-general','data-deck-settings':''},
        h(Row,{label:title(),description:dd?'DroidDeck':text('内置环境','Built-in environment')},
          button(text('切换环境','Switch environment'),()=>bridge.openRuntimeEnvironment())),
        dd && h(Row,{label:text('后台守护','Background supervision'),description:text('离开应用后，继续检查 DroidDeck 中的 DSH。','Monitor the DroidDeck DSH service while the app is in the background.')},
          h(Switch,{label:text('后台守护','Background supervision'),checked:state.supervise,onChange:value=>{bridge.setDeckSupervision(value);setState(read())}})),
        dd && h(Row,{label:text('本应用电池优化','Battery optimization for this app'),description:state.battery?text('已豁免 Android 电池优化','Exempt from Android battery optimization'):text('由系统管理','Managed by Android')},
          button(settings,()=>bridge.openDeckPowerSettings(false))),
        dd && h(Row,{label:text('DroidDeck 电池优化','Battery optimization for DroidDeck'),description:state.ddBattery?text('已豁免 Android 电池优化','Exempt from Android battery optimization'):text('由系统管理','Managed by Android')},
          button(settings,()=>bridge.openDeckPowerSettings(true))))
    }
    function apply(ctx) {
      if (!/DeepCodeDeck\/(DroidDeck|Builtin)\b/.test(navigator.userAgent)) return
      if (/DeepCodeDeck\/DroidDeck\b/.test(navigator.userAgent)) {
        ctx.effect(() => {
          let pending = false
          const sync = () => {
            if (!pending || document.visibilityState !== 'visible') return
            pending = false
            ctx.connection.reconnect()
          }
          const resume = () => { pending = true; sync() }
          window.addEventListener('deck-workspace-resume',resume)
          document.addEventListener('visibilitychange',sync)
          return () => {
            window.removeEventListener('deck-workspace-resume',resume)
            document.removeEventListener('visibilitychange',sync)
          }
        }, 'deck: recover session streams on return')
      }
      ctx.slots.inject('settings.section',()=>ctx.slots.register({
        name:'settings.section',id:'deck-environment',order:96.5,label:title
      },EnvironmentSettings))
    }
    return {inject:['slots','connection'],apply}
  }
})
