import * as React from 'react';
import { Button, TextBox } from '../everyarrow-controls';
import type { IconType } from 'react-icons';
import _ from 'lodash';
import * as MdIcons from 'react-icons/md';
import synonyms from './synonyms';

const UPDATE_SEARCH_INDEX_WAIT_MS = 220;
const MAX_ICONS = 100;
const SearchIcon = MdIcons['MdSearch'];

interface SearchableIcon { name: string; Component: IconType; searchable: string }
const IconsComp = (props: { icons: SearchableIcon[]; handleOpenClick: (name: string) => void }) => {
  const { icons, handleOpenClick } = props;

  return (
    <div>
      {icons.map(({ Component, name }) => {
        return (
          <div
            className="inline-flex flex-col mx-1 max-w-[50px]"
            onClick={() => handleOpenClick(name)}
            key={name}
          >
            <div className="p-4 cursor-pointer my-1 rounded hover:bg-white hover:shadow-xl">
              <Component className="text-lg" />
            </div>
            <div className="truncate text-[6px] text-center text-gray-600">
              {name}
            </div>
          </div>
        );
      })}
    </div>
  );
};
const Icons = React.memo(IconsComp);

const allIconsMap: Record<string, SearchableIcon> = {};
const synonymIndex: Record<string, string> = synonyms;

const allIcons = (Object.keys(MdIcons) as Array<keyof typeof MdIcons>)
  .sort()
  .map((name) => {
    let searchable = name.replace(/(MdOutline|Md)/, '');
    if (synonymIndex[searchable]) {
      searchable += ` ${synonymIndex[searchable]}`;
    }

    searchable += ` ${name}`;

    const icon = {
      name,
      Component: MdIcons[name],
      searchable: searchable.toLowerCase(),
    };
    allIconsMap[name] = icon;
    return icon;
  });

function searchIconKeys(value: string) {
  const terms = value
    .trim()
    .toLowerCase()
    .split(/\s+/)
    .filter(Boolean);

  if (terms.length === 0) {
    return null;
  }

  return allIcons
    .filter((icon) => terms.every((term) => icon.searchable.includes(term)))
    .map((icon) => icon.name);
}

export default function SearchIcons(props: { onSelectionChanged: (event: { selectedIcon: string }) => void }) {
  const [keys, setKeys] = React.useState<string[] | null>(null);
  const [query, setQuery] = React.useState('');
  const { onSelectionChanged } = props;

  const handleOpenClick = (icon: string) => {
    onSelectionChanged({ selectedIcon: icon });
  };

  const updateSearchResults = React.useMemo(
    () =>
      _.debounce((value: string) => {
        if (value === '') {
          setKeys(null);
        } else {
          setKeys(searchIconKeys(value));
        }
      }, UPDATE_SEARCH_INDEX_WAIT_MS),
    []
  );

  React.useEffect(() => {
    updateSearchResults(query);
  }, [query, updateSearchResults]);

  const icons = React.useMemo(
    () => (keys === null ? allIcons : keys.map((key) => allIconsMap[key])),
    [keys]
  );

  let renderText = Math.min(icons.length, MAX_ICONS).toString();
  if (icons.length > MAX_ICONS) renderText += '+';
  if (query !== '') renderText += ' matching';
  renderText += ' icons';

  return (
    <>
      <div className="flex items-center gap-2 mb-2.5">
        <SearchIcon className="text-2xl text-gray-500 self-end" />
        <TextBox
          autoFocus
          stylingMode="underlined"
          valueChangeEvent="keyup"
          value={query}
          onValueChanged={({ value }) => setQuery(value)}
          placeholder="Search icons…"
          className="w-full"
        />
        <Button
          className="!min-w-max !px-2"
          onClick={() => handleOpenClick('')}
          stylingMode="text"
        >
          Reset icon
        </Button>
      </div>
      <div className="text-sm mb-2 text-slate-500">{renderText}</div>
      <Icons
        icons={icons.slice(0, MAX_ICONS)}
        handleOpenClick={handleOpenClick}
      />
    </>
  );
}
